package local.kontur.remote;

import java.net.InetAddress;

public final class DspRouteTest {
    private static void check(InetAddress target, boolean direct, boolean expected) {
        if (DspRoute.allowed(target, direct) != expected)
            throw new AssertionError("target=" + target + ", direct=" + direct);
    }

    public static void main(String[] args) throws Exception {
        for (boolean direct : new boolean[]{false, true}) {
            for (String address : new String[]{"10.0.0.1", "10.0.2.2", "10.255.255.254",
                    "172.16.0.1", "172.31.255.254", "192.168.0.1", "192.168.255.254"})
                check(Ipv4Address.parse(address), direct, true);
            for (String address : new String[]{"9.255.255.254", "11.0.0.1", "172.15.255.254",
                    "172.32.0.1", "192.167.255.254", "192.169.0.1", "169.254.1.1",
                    "100.64.0.1", "203.0.113.1"})
                check(Ipv4Address.parse(address), direct, direct);
            for (String address : new String[]{"127.0.0.1", "0.0.0.0", "224.0.0.1",
                    "255.255.255.255", "fd00::1"})
                check(InetAddress.getByName(address), direct, false);
            check(null, direct, false);
        }
    }
}
