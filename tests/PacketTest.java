package tv.streamfix;

import java.io.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

public final class PacketTest {
    static final String SPS = "0000000167640028";
    static final String PPS = "00000168deadbeef";
    static final String AUD = "000000010910";
    static final String SEI = "0000010601013080";
    static final String IDR = "000001658854";
    static final String BAD = SPS + PPS + AUD + IDR;
    static final String GOOD = AUD + SPS + PPS + IDR;
    static final String HEADER = "4741013003100000000001e000008080052100010001";
    static final int PES_LENGTH_LOW = 188 + 13; // Video PES starts at byte 8 of packet two.

    static byte[] packet(String hex) {
        byte[] packet = new byte[188];
        Arrays.fill(packet, (byte) 0xff);
        for (int i = 0; i < hex.length(); i += 2)
            packet[i / 2] = (byte) Integer.parseInt(hex.substring(i, i + 2), 16);
        return packet;
    }

    static byte[] stream(String payload) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.writeBytes(packet("471fff10"));
        data.writeBytes(packet(HEADER + payload));
        data.writeBytes(packet("47010110"));
        return data.toByteArray();
    }

    static byte[] withAffectedTail(byte[] stream, int length) {
        byte[] data = Arrays.copyOf(stream, stream.length + length);
        System.arraycopy(packet(HEADER + BAD), 0, data, stream.length, length);
        return data;
    }

    static void check(byte[] input, byte[] expected, int changes, int chunk) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicLong count = new AtomicLong();
        Transport.copy(new ByteArrayInputStream(input) {
            public int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(chunk, len));
            }
        }, output, count);
        if (!Arrays.equals(expected, output.toByteArray()) || count.get() != changes)
            throw new AssertionError("Wrong bytes or count with chunk " + chunk + ", repairs " + count);
    }

    public static void main(String[] args) throws IOException {
        check(stream(BAD), stream(GOOD), 1, 13);
        String slices = IDR + "00000001654221";
        check(stream(SPS + PPS + AUD + SEI + slices),
                stream(AUD + SPS + PPS + SEI + slices), 1, 1);
        String shortAud = "0000010910";
        String fourByteSei = "00" + SEI;
        check(stream(SPS + PPS + shortAud + fourByteSei + IDR),
                stream(shortAud + SPS + PPS + fourByteSei + IDR), 1, 188);
        byte[] repaired = stream(AUD + SPS + PPS + SEI + slices);
        check(repaired, repaired, 0, 13);
        String emptySei = "00000106";
        String seiWithRefIdc = "0000012601013080";
        String nonIdr = "000001418854";
        String filler = "0000010cff80";
        for (String afterAud : new String[]{emptySei + IDR, emptySei + "0000" + IDR,
                seiWithRefIdc + IDR, SEI, SEI + nonIdr + IDR, SEI + SEI + IDR, filler + IDR}) {
            byte[] data = stream(SPS + PPS + AUD + afterAud);
            check(data, data, 0, 7);
        }
        for (String pattern : new String[]{GOOD, SPS + PPS + IDR, SPS + PPS + AUD,
                SPS + PPS + "0000010930" + IDR, BAD.replace("658854", "418854")})
            check(stream(pattern), stream(pattern), 0, 7);
        for (String header : new String[]{"47c10130", "474101b0", "47410130ff", "47010130",
                HEADER.replace("01e0", "01c0"), HEADER.replace("808005", "8080ff")}) {
            byte[] data = stream(BAD);
            System.arraycopy(packet(header + BAD), 0, data, 188, 188);
            check(data, data, 0, 2);
        }
        for (String pattern : new String[]{"00000167" + PPS + AUD + IDR,
                SPS + "00000168" + AUD + IDR})
            check(stream(pattern), stream(pattern), 0, 13);
        byte[] bounded = stream(BAD);
        bounded[PES_LENGTH_LOW] = 10; // PES ends two bytes into the parameter sets.
        check(bounded, bounded, 0, 13);
        // The IDR start code fits, but its NAL header is outside the declared PES.
        String prefix = SPS + PPS + AUD + SEI;
        byte[] truncated = stream(prefix + IDR);
        truncated[PES_LENGTH_LOW] = (byte) (8 + prefix.length() / 2 + 3);
        check(truncated, truncated, 0, 13);
        // The same boundary at the end of the TS packet, with the next packet buffered.
        String padding = "ff".repeat(188 - (HEADER + prefix).length() / 2 - 3);
        byte[] split = stream(prefix + padding + "000001");
        check(split, split, 0, 8192);
        for (int sync : new int[]{0, 188, 376}) {
            // Keep a later affected packet intact even when the second sync byte is missing.
            byte[] nonTs = withAffectedTail(stream(BAD), 188);
            nonTs[sync] = 0;
            check(nonTs, nonTs, 0, 29);
        }
        // A complete matching packet is insufficient without the full three-packet probe.
        byte[] shortData = Arrays.copyOf(stream(BAD), 3 * 188 - 1);
        // Even a single byte before three complete packets prevents repair.
        byte[] aligned = stream(BAD);
        byte[] unaligned = new byte[aligned.length + 1];
        System.arraycopy(aligned, 0, unaligned, 1, aligned.length);
        for (int chunk : new int[]{1, 13, 187, 188, 8192}) {
            check(shortData, shortData, 0, chunk);
            check(unaligned, unaligned, 0, chunk);
            check(aligned, stream(GOOD), 1, chunk);
            // The final header sequence fits, but its packet is one byte short.
            check(withAffectedTail(aligned, 187), withAffectedTail(stream(GOOD), 187), 1, chunk);
        }
        System.out.println("Packet tests passed");
    }
}
