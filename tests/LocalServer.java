package tv.streamfix;

public final class LocalServer {
    public static void main(String[] args) throws Exception {
        try (Relay server = new Relay(args[0])) {
            server.start();
            System.out.println("Ready");
            // Expose the same repair count shown on the TV without adding an HTTP route.
            while (System.in.read() != -1) System.out.println(server.repairs.get());
        }
    }
}
