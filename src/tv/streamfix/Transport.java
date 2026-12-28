package tv.streamfix;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicLong;

/** Bounded streaming filter. Only the bytes of a single video PES start may change. */
final class Transport {
    private static final int SIZE = 188;

    static void copy(InputStream input, OutputStream output, AtomicLong repairs) throws IOException {
        byte[] data = new byte[32768];
        int used = 0;
        boolean probing = true;
        int n;
        while ((n = input.read(data, used, data.length - used)) != -1) {
            used += n;
            int start = 0;
            if (probing) {
                if (used < 3 * SIZE) continue;
                probing = false;
                while (start < SIZE && (data[start] != 0x47 || data[start + SIZE] != 0x47
                        || data[start + 2 * SIZE] != 0x47)) start++;
                if (start == SIZE) {
                    output.write(data, 0, used);
                    while ((n = input.read(data)) != -1) output.write(data, 0, n);
                    return;
                }
            }
            int end = used - (used - start) % SIZE;
            for (int i = start; i < end; i += SIZE) {
                if (repair(data, i)) repairs.incrementAndGet();
            }
            if (end > 0) output.write(data, 0, end);
            used -= end;
            System.arraycopy(data, end, data, 0, used);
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
                || (b[pes + 3] & 0xf0) != 0xe0 || (b[pes + 6] & 0xf0) != 0x80)
            return false;
        int lengthField = (b[pes + 4] & 255) * 256 + (b[pes + 5] & 255);
        if (lengthField != 0) end = Math.min(end, pes + 6 + lengthField);
        int start = pes + 9 + (b[pes + 8] & 255);
        int sps = matchingNalHeader(b, start, end, 7);
        if (sps < 0) return false;
        int ppsStart = nextStartCode(b, sps, end, 5);
        int pps = matchingNalHeader(b, ppsStart, end, 8);
        if (pps < 0) return false;
        int delimiter = nextStartCode(b, pps, end, 3);
        int aud = matchingNalHeader(b, delimiter, end, 9);
        if (aud < 0 || aud + 2 >= end || b[aud] != 9 || b[aud + 1] != 0x10) return false;

        // A single SEI may precede the first IDR slice. Leave both in place.
        int afterAud = aud + 2;
        int sei = matchingNalHeader(b, afterAud, end, 6);
        int idrStart = sei < 0 ? afterAud : nextStartCode(b, sei, end, 3);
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

    // Return end if the current unit is too short to identify a repair candidate.
    private static int nextStartCode(byte[] b, int header, int end, int minBytes) {
        int p = header + 1;
        while (p + 3 < end) {
            if (b[p] == 0 && b[p + 1] == 0 && (b[p + 2] == 1
                    || (b[p + 2] == 0 && b[p + 3] == 1))) break;
            p++;
        }
        // Trailing zero padding belongs to the stream but cannot supply missing fields.
        int limit = p;
        while (limit > header + 1 && b[limit - 1] == 0) limit--;
        return limit - header - 1 >= minBytes ? p : end;
    }

    private static int matchingNalHeader(byte[] b, int p, int end, int type) {
        if (p + 3 >= end || b[p] != 0 || b[p + 1] != 0) return -1;
        int one = p + (b[p + 2] == 0 ? 3 : 2);
        if (one + 1 >= end || b[one] != 1) return -1;
        int header = b[one + 1];
        if ((header & 0x9f) != type) return -1; // Forbidden bit and unit type.
        boolean reference = (header & 0x60) != 0;
        return reference == (type != 6 && type != 9) ? one + 1 : -1;
    }
}
