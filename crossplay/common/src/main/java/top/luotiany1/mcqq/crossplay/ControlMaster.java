package top.luotiany1.mcqq.crossplay;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;

/** Readiness check for the optional, local C++ control service. */
final class ControlMaster {
    private final int port;

    ControlMaster(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid Master port");
        }
        this.port = port;
    }

    String readiness() {
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http", "127.0.0.1", port, "/readyz");
            connection = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
            connection.setConnectTimeout(1500);
            connection.setReadTimeout(2500);
            connection.setInstanceFollowRedirects(false);
            int status = connection.getResponseCode();
            return status == 200 ? "C++ Master is ready." : "C++ Master returned HTTP " + status + ".";
        } catch (IOException failure) {
            return "C++ Master did not respond (" + failure.getClass().getSimpleName() + ").";
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
