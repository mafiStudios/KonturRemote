package local.kontur.remote;

import java.io.IOException;
import java.net.InetAddress;

public final class Ipv4AddressTest {
    private static void ok(String text, String expected) throws Exception {
        InetAddress actual = Ipv4Address.parse(text);
        if (!expected.equals(actual.getHostAddress())) {
            throw new AssertionError(text + " -> " + actual.getHostAddress());
        }
    }

    private static void bad(String text) throws Exception {
        try {
            Ipv4Address.parse(text);
            throw new AssertionError("Accepted invalid address: " + text);
        } catch (IOException expected) {
            // expected
        }
    }

    public static void main(String[] args) throws Exception {
        ok("192.168.1.10", "192.168.1.10");
        ok("10.0.0.2", "10.0.0.2");
        ok("172.16.0.1", "172.16.0.1");
        ok("192.168.4.1", "192.168.4.1");
        ok(" 192.168.1.10 ", "192.168.1.10");
        ok("192.168.1.0", "192.168.1.0");
        bad(null);
        bad("");
        bad("192.168.1");
        bad("192.168.1.256");
        bad("192.168.1.-1");
        bad("example.com");
        bad("0.0.0.0");
        bad("127.0.0.1");
        bad("224.0.0.1");
        bad("255.255.255.255");
        System.out.println("PASS: IPv4 literal validation");
    }
}
