import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** Loopback-only health check for the Fargate container. */
public final class Health {
    public static void main(String[] args) {
        try {
            var url = URI.create("http://127.0.0.1:8081/actuator/health").toURL();
            var c = (HttpURLConnection) url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(1800);
            c.setReadTimeout(2300);
            if (c.getResponseCode() == 200) {
                try (var stream = c.getInputStream()) {
                    String status = new String(stream.readNBytes(1024), StandardCharsets.UTF_8);
                    if (status.replaceAll("\\s+", "").contains("\"status\":\"UP\"")) {
                        System.out.println("UP");
                        return;
                    }
                }
            }
        } catch (Exception ex) {
            // Avoid emitting application details in task health logs.
        }
        System.exit(1);
    }
}
