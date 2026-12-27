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
        return stream(payload, "");
    }

    static byte[] stream(String payload, String continuation) {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.writeBytes(packet("471fff10"));
        data.writeBytes(packet(HEADER + payload));
        data.writeBytes(packet("47010111" + continuation));
        return data.toByteArray();
    }

    static void check(byte[] input, byte[] expected, int changes, int chunk) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicLong count = new AtomicLong();
        Transport.copy(new ByteArrayInputStream(input) {
            public int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(chunk, len));
            }
        }, output, count, -1);
        if (!Arrays.equals(expected, output.toByteArray()) || count.get() != changes)
            throw new AssertionError("Wrong bytes or count with chunk " + chunk + ", repairs " + count);
    }

    public static void main(String[] args) throws IOException {
        check(stream(BAD), stream(GOOD), 1, 13);
        String slices = IDR + "00000001654221";
        byte[] repaired = stream(AUD + SPS + PPS + SEI + slices);
        check(stream(SPS + PPS + AUD + SEI + slices), repaired, 1, 1);
        check(repaired, repaired, 0, 13);
        String shortAud = "0000010910";
        String fourByteSei = "00" + SEI;
        check(stream(SPS + PPS + shortAud + fourByteSei + IDR),
                stream(shortAud + SPS + PPS + fourByteSei + IDR), 1, 188);
        String emptySei = "00000106";
        String seiWithRefIdc = "0000012601013080";
        String nonIdr = "000001418854";
        String filler = "0000010cff80";
        for (String afterAud : new String[]{seiWithRefIdc + IDR, SEI, SEI + nonIdr + IDR,
                SEI + SEI + IDR, filler + IDR}) {
            byte[] data = stream(SPS + PPS + AUD + afterAud);
            check(data, data, 0, 7);
        }
        for (String pattern : new String[]{GOOD, SPS + PPS + IDR, SPS + PPS + AUD,
                SPS + PPS + "0000010930" + IDR, SPS + PPS + "0000012910" + IDR,
                BAD.replace("658854", "418854")})
            check(stream(pattern), stream(pattern), 0, 7);
        for (String header : new String[]{"47c10130", "474101b0", "47410130ff", "47010130",
                HEADER.replace("01e0", "01c0"), HEADER.replace("808005", "8080ff")}) {
            byte[] data = stream(BAD);
            System.arraycopy(packet(header + BAD), 0, data, 188, 188);
            check(data, data, 0, 2);
        }
        for (String empty : new String[]{"", "0000", "80", "800000"}) {
            for (String pattern : new String[]{"00000167" + empty + PPS + AUD + IDR,
                    SPS + "00000168" + empty + AUD + IDR,
                    SPS + PPS + AUD + emptySei + empty + IDR})
                check(stream(pattern), stream(pattern), 0, 13);
        }
        // IDR, SPS and PPS require a nonzero nal_ref_idc in both layouts.
        for (String metadata : new String[]{"", SEI}) {
            String pattern = SPS + PPS + AUD + metadata + IDR;
            for (String invalid : new String[]{pattern.replace("0165", "0105"),
                    pattern.replace("0167", "0107"), pattern.replace("0168", "0108")})
                check(stream(invalid), stream(invalid), 0, 13);
            for (String idr : new String[]{"000001258854", "000001458854"})
                check(stream(SPS + PPS + AUD + metadata + idr),
                        stream(AUD + SPS + PPS + metadata + idr), 1, 13);
        }
        byte[] bounded = stream(BAD);
        bounded[PES_LENGTH_LOW] = 10; // PES ends two bytes into the parameter sets.
        check(bounded, bounded, 0, 13);
        // The IDR start code fits, but its NAL header is outside the declared PES.
        String prefix = SPS + PPS + AUD + SEI;
        byte[] truncated = stream(prefix + IDR);
        truncated[PES_LENGTH_LOW] = (byte) (8 + prefix.length() / 2 + 3);
        check(truncated, truncated, 0, 13);
        // Put the entire IDR or just its header and slice in the next TS payload.
        // Only repair when the header (0x65) still fits in the first packet.
        for (int idrBytes : new int[]{0, 3, 4}) {
            String padding = "00".repeat(188 - (HEADER + prefix).length() / 2 - idrBytes);
            String tail = padding + IDR.substring(0, idrBytes * 2);
            String continuation = IDR.substring(idrBytes * 2);
            byte[] split = stream(prefix + tail, continuation);
            if (idrBytes == 4)
                check(split, stream(AUD + SPS + PPS + SEI + tail, continuation), 1, 8192);
            else
                check(split, split, 0, 8192);
        }
        byte[] nonTs = stream(BAD);
        nonTs[0] = 0;
        check(nonTs, nonTs, 0, 29);
        byte[] shortData = Arrays.copyOf(stream(BAD), 280);
        check(shortData, shortData, 0, 1);
        // A byte-range seek starts inside the previous packet and may end mid-packet.
        for (int chunk : new int[]{1, 13, 187, 188, 8192}) {
            byte[] input = Arrays.copyOfRange(stream(BAD), 57, 1101);
            byte[] expected = Arrays.copyOfRange(stream(GOOD), 57, 1101);
            input[507] = expected[507] = 0x47;
            check(input, expected, 1, chunk);
        }
        System.out.println("Packet tests passed");
    }
}
