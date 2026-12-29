package local.kontur.remote;

import java.net.Inet4Address;
import java.net.InetAddress;

/** A specific on-link Wi-Fi route may use non-private addressing. */
final class DspRoute {
    private DspRoute() {}

    static boolean allowed(InetAddress target, boolean direct) {
        if (!(target instanceof Inet4Address) || target.isAnyLocalAddress()
                || target.isLoopbackAddress() || (target.getAddress()[0] & 255) >= 224) {
            return false;
        }
        // Without proof of an on-link route, only RFC 1918 destinations are eligible.
        return direct || target.isSiteLocalAddress();
    }
}
