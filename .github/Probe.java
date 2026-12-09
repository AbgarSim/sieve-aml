import java.net.URI;
import java.net.http.*;
import java.time.Duration;
public class Probe {
    public static void main(String[] a) throws Exception {
        String u = "https://oig.hhs.gov/exclusions/downloadables/UPDATED.csv";
        for (HttpClient.Version v : new HttpClient.Version[] {HttpClient.Version.HTTP_2, HttpClient.Version.HTTP_1_1}) {
            for (int i = 0; i < 4; i++) {
                HttpClient c = HttpClient.newBuilder().version(v).connectTimeout(Duration.ofSeconds(30)).followRedirects(HttpClient.Redirect.NORMAL).build();
                long t = System.nanoTime();
                try {
                    HttpResponse<byte[]> r = c.send(HttpRequest.newBuilder(URI.create(u)).header("User-Agent", "sieve-aml/1.0").header("Accept", "text/csv").timeout(Duration.ofSeconds(120)).build(), HttpResponse.BodyHandlers.ofByteArray());
                    System.out.println(v + " " + r.statusCode() + " " + r.body().length + "B " + (System.nanoTime() - t) / 1_000_000 + "ms " + r.version());
                } catch (Exception e) {
                    System.out.println(v + " FAIL " + e + " cause=" + e.getCause() + " " + (System.nanoTime() - t) / 1_000_000 + "ms");
                }
            }
        }
    }
}
