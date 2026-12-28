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
    static final int PES_START = 188 + 8; // Video PES starts at byte 8 of packet two.
    static final int PES_LENGTH_LOW = PES_START + 5;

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

    static byte[] check(byte[] input, byte[] expected, int changes, int chunk) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicLong count = new AtomicLong();
        Transport.copy(new ByteArrayInputStream(input) {
            public int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(chunk, len));
            }
        }, output, count);
        byte[] actual = output.toByteArray();
        if (!Arrays.equals(expected, actual) || count.get() != changes)
            throw new AssertionError("Wrong bytes or count with chunk " + chunk + ", repairs " + count);
        return actual;
    }

    static void checkSingleRepair(String sets, String aud, String picture, int chunk) throws IOException {
        byte[] misplaced = stream(sets + aud + picture);
        byte[] expected = stream(aud + sets + picture);
        byte[] repaired = check(misplaced, expected, 1, chunk);
        check(repaired, expected, 0, 13);
    }

    static void supportedLayouts() throws IOException {
        checkSingleRepair(SPS + PPS, AUD, IDR, 13);
        String slices = IDR + "00000001654221";
        checkSingleRepair(SPS + PPS, AUD, SEI + slices, 1);
        String shortAud = "0000010910";
        String fourByteSei = "00" + SEI;
        checkSingleRepair(SPS + PPS, shortAud, fourByteSei + IDR, 188);
    }

    static void headerOnlyMatches() throws IOException {
        String emptySei = "00000106";
        String seiWithRefIdc = "0000012601013080";
        for (String sei : new String[]{emptySei, emptySei + "0000", seiWithRefIdc})
            checkSingleRepair(SPS + PPS, AUD, sei + IDR, 7);
        String headerOnlySets = "00000107" + "0000000108";
        String idrWithoutRef = "000001058854";
        checkSingleRepair(headerOnlySets, AUD, idrWithoutRef, 13);
    }

    static void unsupportedLayouts() throws IOException {
        String nonIdr = "000001418854";
        String filler = "0000010cff80";
        for (String afterAud : new String[]{SEI, SEI + nonIdr + IDR, SEI + SEI + IDR, filler + IDR}) {
            byte[] data = stream(SPS + PPS + AUD + afterAud);
            check(data, data, 0, 7);
        }
        for (String pattern : new String[]{SPS + PPS + IDR, SPS + PPS + AUD,
                SPS + PPS + "0000010930" + IDR, SPS + PPS + "0000012910" + IDR,
                SPS + PPS + AUD + nonIdr, filler + BAD})
            check(stream(pattern), stream(pattern), 0, 7);
    }

    static void invalidPacketHeaders() throws IOException {
        for (String header : new String[]{
                HEADER.replace("4741", "47c1"),     // transport error
                HEADER.replace("3003", "30ff"),     // adaptation field overrun
                HEADER.replace("4741", "4701"),     // continuation packet
                HEADER.replace("01e0", "01c0"),     // audio PES
                HEADER.replace("808005", "8080ff")  // PES header overrun
        }) {
            byte[] data = stream(BAD);
            System.arraycopy(packet(header + BAD), 0, data, 188, 188);
            check(data, data, 0, 2);
        }
    }

    static void scrambledPackets() throws IOException {
        for (String payload : new String[]{BAD, SPS + PPS + AUD + SEI + IDR}) {
            for (int control = 1; control <= 3; control++) {
                byte[] ts = stream(payload);
                ts[188 + 3] |= (byte) (control << 6);
                check(ts, ts, 0, 2);
                byte[] pes = stream(payload);
                pes[PES_START + 6] |= (byte) (control << 4);
                check(pes, pes, 0, 2);
            }
        }
    }

    static void declaredPesBoundary() throws IOException {
        byte[] bounded = stream(BAD);
        bounded[PES_LENGTH_LOW] = 10; // PES ends two bytes into the parameter sets.
        check(bounded, bounded, 0, 13);
        // A declared PES ending with the first IDR header qualifies. One byte less does not.
        String prefix = SPS + PPS + AUD + SEI;
        String corrected = AUD + SPS + PPS + SEI;
        byte[] limited = stream(prefix + IDR);
        byte[] expectedLimited = stream(corrected + IDR);
        limited[PES_LENGTH_LOW] = expectedLimited[PES_LENGTH_LOW] = (byte) (8 + prefix.length() / 2 + 4);
        check(limited, expectedLimited, 1, 13);
        limited[PES_LENGTH_LOW]--;
        check(limited, limited, 0, 13);
    }

    static void packetBoundary() throws IOException {
        String prefix = SPS + PPS + AUD + SEI;
        // The slice can continue in the next packet if its header fits in this one.
        String padding = "ff".repeat(188 - (HEADER + prefix).length() / 2 - 4);
        String lastHeader = padding + "00000165";
        checkSingleRepair(SPS + PPS, AUD, SEI + lastHeader, 8192);
        // Buffer a real IDR header one byte beyond the last complete packet.
        byte[] split = Arrays.copyOf(stream(""), 3 * 188 + 1);
        System.arraycopy(packet(HEADER + prefix + padding + "ff000001"), 0, split, 2 * 188, 188);
        split[3 * 188] = 0x65;
        check(split, split, 0, 8192);
    }

    static void syncAndFragmentedReads() throws IOException {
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
    }

    public static void main(String[] args) throws IOException {
        supportedLayouts();
        headerOnlyMatches();
        unsupportedLayouts();
        invalidPacketHeaders();
        scrambledPackets();
        declaredPesBoundary();
        packetBoundary();
        syncAndFragmentedReads();
        System.out.println("Packet tests passed");
    }
}
