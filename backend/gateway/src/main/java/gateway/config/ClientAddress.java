package gateway.config;

import com.google.common.net.InetAddresses;

import jakarta.servlet.http.HttpServletRequest;

public final class ClientAddress {
    private ClientAddress() {
    }

    /**
     * The address of the client. X-Forwarded-For is only believed when a proxy in
     * our own network sent it, and only its last entry: that proxy added it, while
     * the entries before it come from the client.
     */
    public static String of(HttpServletRequest request) {
        String peer = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || !isInternal(peer)) {
            return peer;
        }
        String last = forwarded.substring(forwarded.lastIndexOf(',') + 1).trim();
        return InetAddresses.isInetAddress(last) ? last : peer;
    }

    private static boolean isInternal(String address) {
        if (!InetAddresses.isInetAddress(address)) {
            return false;
        }
        var parsed = InetAddresses.forString(address);
        return parsed.isLoopbackAddress() || parsed.isSiteLocalAddress();
    }
}
