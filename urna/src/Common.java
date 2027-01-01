import com.sun.net.httpserver.HttpServer;
import java.math.BigInteger;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.Executors;

final class Common {
    static final String ELECTION = "izbor-1";
    static final int OPTIONS = 3;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    static String sha(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    /** Разтяга SHA-256 до 2048 бита (същото прави и браузърът). */
    static BigInteger fdh(String s, BigInteger n) throws Exception {
        StringBuilder h = new StringBuilder();
        for (int i = 0; i < 8; i++) h.append(sha(i + "|" + s));
        return new BigInteger(h.toString(), 16).mod(n);
    }

    /** Бюлетина: публичен_ключ,избор,подпис_на_избирателя,подпис_на_комисията */
    static boolean validBallot(String line, BigInteger n, BigInteger e) {
        try {
            String[] p = line.split(",");
            if (p.length != 4) return false;
            int choice = Integer.parseInt(p[1]);
            if (choice < 0 || choice >= OPTIONS || !p[1].equals("" + choice)) return false;
            if (!new BigInteger(p[3], 16).modPow(e, n).equals(fdh(p[0], n))) return false;
            PublicKey key = KeyFactory.getInstance("EC")
                    .generatePublic(new X509EncodedKeySpec(HexFormat.of().parseHex(p[0])));
            Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
            s.initVerify(key);
            s.update((ELECTION + "|" + choice).getBytes(StandardCharsets.UTF_8));
            return s.verify(HexFormat.of().parseHex(p[2]));
        } catch (Exception ex) {
            return false;
        }
    }

    interface Handler { String handle(String path, String body) throws Exception; }

    static void serve(int port, Handler handler) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", x -> {
            int code = 200;
            String out;
            String path = x.getRequestURI().getPath();
            try {
                byte[] in = x.getRequestBody().readNBytes(1_000_000);
                out = handler.handle(path, new String(in, StandardCharsets.UTF_8));
            } catch (Exception ex) {
                code = 400;
                out = String.valueOf(ex.getMessage());
            }
            byte[] bytes = out.getBytes(StandardCharsets.UTF_8);
            x.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
            x.getResponseHeaders().set("Content-Type",
                    (path.equals("/") ? "text/html" : "text/plain") + "; charset=utf-8");
            x.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
            x.getResponseBody().write(bytes);
            x.close();
        });
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
    }

    /** GET при body == null, иначе POST. Връща null при грешка или недостъпен сървър. */
    static String call(String url, String body) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(4));
            if (body != null) b.POST(HttpRequest.BodyPublishers.ofString(body));
            HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return r.statusCode() == 200 ? r.body() : null;
        } catch (Exception ex) {
            return null;
        }
    }
}
