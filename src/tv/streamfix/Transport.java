package tv.streamfix;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicLong;

/** Bounded streaming filter. Only the bytes of a single video PES start may change. */
final class Transport {
    private static final int SIZE = 188;

    static void copy(InputStream input, OutputStream output, AtomicLong repairs, long rangeStart) throws IOException {
        byte[] data = new byte[32768];
        int used = 0;
        boolean probing = true;
        int n;
        while ((n = input.read(data, used, data.length - used)) != -1) {
            used += n;
            if (probing) {
                if (used < 3 * SIZE) continue;
                probing = false;
                int offset = 0;
                while (offset < SIZE && (data[offset] != 0x47 || data[offset + SIZE] != 0x47
                        || data[offset + 2 * SIZE] != 0x47)) offset++;
                if (offset == SIZE) {
                    output.write(data, 0, used);
                    while ((n = input.read(data)) != -1) output.write(data, 0, n);
                    return;
                }
                output.write(data, 0, offset);
                used -= offset;
                System.arraycopy(data, offset, data, 0, used);
            }
            int end = used - used % SIZE;
            for (int i = 0; i < end; i += SIZE) {
                if (repair(data, i)) repairs.incrementAndGet();
            }
            if (end > 0) output.write(data, 0, end);
            used -= end;
            System.arraycopy(data, end, data, 0, used);
        }
        // Short ranges can end before three sync bytes arrive. Use the server's
        // absolute byte position and require the complete matching packet.
        if (probing && rangeStart >= 0) {
            int offset = (int) ((SIZE - rangeStart % SIZE) % SIZE);
            for (int i = offset; i + SIZE <= used; i += SIZE) {
                if (repair(data, i)) repairs.incrementAndGet();
            }
        }
        if (used > 0) output.write(data, 0, used);
    }

    private static boolean repair(byte[] b, int i) {
        if (b[i] != 0x47 || (b[i + 1] & 0xc0) != 0x40 || (b[i + 3] & 0xd0) != 0x10)
            return false; // Requires error-free, unscrambled payload unit start.
        int end = i + SIZE;
        int pes = i + 4;
        if ((b[i + 3] & 0x20) != 0) pes += 1 + (b[pes] & 255);
        if (pes + 9 > end || b[pes] != 0 || b[pes + 1] != 0 || b[pes + 2] != 1
                || (b[pes + 3] & 0xf0) != 0xe0 || (b[pes + 6] & 0xc0) != 0x80)
            return false;
        int lengthField = (b[pes + 4] & 255) * 256 + (b[pes + 5] & 255);
        if (lengthField != 0) end = Math.min(end, pes + 6 + lengthField);
        int start = pes + 9 + (b[pes + 8] & 255);
        int sps = matchingNalHeader(b, start, end, 7);
        if (sps < 0) return false;
        int ppsStart = findStartCode(b, sps + 1, end);
        if (!hasPayload(b, sps, ppsStart)) return false;
        int pps = matchingNalHeader(b, ppsStart, end, 8);
        if (pps < 0) return false;
        int delimiter = findStartCode(b, pps + 1, end);
        if (!hasPayload(b, pps, delimiter)) return false;
        int aud = matchingNalHeader(b, delimiter, end, 9);
        if (aud < 0 || aud + 2 >= end || b[aud + 1] != 0x10) return false;

        // A single SEI may precede the first IDR slice. Leave both in place.
        int afterAud = aud + 2;
        int sei = matchingNalHeader(b, afterAud, end, 6);
        int idrStart = afterAud;
        if (sei >= 0) {
            idrStart = findStartCode(b, sei + 1, end);
            if (!hasPayload(b, sei, idrStart)) return false;
        }
        if (matchingNalHeader(b, idrStart, end, 5) < 0) return false;

        // Preserve the delimiter's original three- or four-byte Annex B start code.
        int length = aud + 2 - delimiter;
        System.arraycopy(b, start, b, start + length, delimiter - start);
        for (int j = 0; j < length - 3; j++) b[start + j] = 0;
        b[start + length - 3] = 1;
        b[start + length - 2] = 9;
        b[start + length - 1] = 0x10;
        return true;
    }

    private static boolean hasPayload(byte[] b, int header, int end) {
        int start = header + 1;
        // Ignore Annex B padding. A lone RBSP stop bit carries no data.
        while (end > start && b[end - 1] == 0) end--;
        return end > start && (end > start + 1 || b[start] != (byte) 0x80);
    }

    private static int findStartCode(byte[] b, int p, int end) {
        while (p + 3 < end) {
            if (b[p] == 0 && b[p + 1] == 0 && (b[p + 2] == 1
                    || (b[p + 2] == 0 && b[p + 3] == 1))) break;
            p++;
        }
        return p;
    }

    private static int matchingNalHeader(byte[] b, int p, int end, int type) {
        if (p + 3 >= end || b[p] != 0 || b[p + 1] != 0) return -1;
        int one = p + (b[p + 2] == 0 ? 3 : 2);
        int header = one + 1;
        if (header >= end || b[one] != 1 || (b[header] & 0x9f) != type) return -1;
        // nal_ref_idc must be nonzero for IDR, SPS and PPS, and zero for SEI and AUD.
        boolean requiresReference = type == 5 || type == 7 || type == 8;
        boolean isReference = (b[header] & 0x60) != 0;
        return isReference == requiresReference ? header : -1;
    }
}
