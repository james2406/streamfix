package tv.streamfix;

public final class LocalServer {
    public static void main(String[] args) throws Exception {
        try (Relay server = new Relay(args[0])) {
            server.start();
            System.out.println("Ready");
            System.in.read();
        }
    }
}
