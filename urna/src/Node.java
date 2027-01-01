import java.math.BigInteger;
import java.nio.file.*;
import java.util.*;

/** Възел: пази копие на веригата, проверява всичко сам и гласува за нови блокове. */
public class Node {
    static final int[] PORTS = {8001, 8002, 8003, 8004};
    static final int QUORUM = 3;
    static int port;
    static BigInteger n, e;
    static Path file;
    static List<String> chain = new ArrayList<>();      // ред: хеш предишен б1|б2|...
    static final Set<String> pool = new LinkedHashSet<>();
    static String lockPrev = "", lockHash = "";
    static long lockTime;

    public static void main(String[] args) throws Exception {
        port = Integer.parseInt(args[0]);
        String key;
        while ((key = Common.call("http://127.0.0.1:8000/key", null)) == null) Thread.sleep(500);
        n = new BigInteger(key.split(" ")[0], 16);
        e = new BigInteger(key.split(" ")[1], 16);
        Files.createDirectories(Path.of("data"));
        file = Path.of("data/node-" + port + ".txt");
        if (Files.exists(file)) {
            List<String> stored = Files.readAllLines(file);
            if (valid(stored)) chain = stored;
            else System.out.println("ПОДМЯНА в " + file + "! Веригата ще бъде изтеглена отново.");
        }
        Common.serve(port, Node::handle);
        System.out.println("Възел на порт " + port);
        while (true) {
            sync();
            Thread.sleep(3000);
        }
    }

    static String url(int p, String path) { return "http://127.0.0.1:" + p + path; }

    static String tip() { return chain.isEmpty() ? "0" : chain.get(chain.size() - 1).split(" ")[0]; }

    static Set<String> keys(List<String> blocks) {
        Set<String> result = new HashSet<>();
        for (String block : blocks)
            for (String ballot : block.split(" ")[2].split("\\|")) result.add(ballot.split(",")[0]);
        return result;
    }

    static boolean valid(List<String> blocks) throws Exception {
        String prev = "0";
        Set<String> seen = new HashSet<>();
        for (String block : blocks) {
            String[] p = block.split(" ");
            if (p.length != 3 || !p[1].equals(prev) || !p[0].equals(Common.sha(prev + " " + p[2]))) return false;
            for (String b : p[2].split("\\|"))
                if (!Common.validBallot(b, n, e) || !seen.add(b.split(",")[0])) return false;
            prev = p[0];
        }
        return true;
    }

    static boolean extendsChain(String block) throws Exception {
        List<String> next = new ArrayList<>(chain);
        next.add(block);
        return valid(next);
    }

    static String handle(String path, String body) throws Exception {
        switch (path) {
            case "/": return Files.readString(Path.of("web/index.html"));
            case "/chain": synchronized (Node.class) { return String.join("\n", chain); }
            case "/ballot", "/gossip": {
                if (!Common.validBallot(body, n, e)) throw new IllegalArgumentException("Невалидна бюлетина");
                synchronized (Node.class) {
                    if (pool.contains(body)) return "OK";
                    String k = body.split(",")[0];
                    if (keys(chain).contains(k) || pool.stream().anyMatch(b -> b.startsWith(k + ",")))
                        throw new IllegalArgumentException("Този ключ вече е гласувал");
                    pool.add(body);
                }
                if (path.equals("/ballot"))
                    for (int p : PORTS) if (p != port) Common.call(url(p, "/gossip"), body);
                return "OK";
            }
            case "/seal": return seal();
            case "/vote": synchronized (Node.class) {
                if (!extendsChain(body)) return "NO";
                String[] p = body.split(" ");
                boolean locked = p[1].equals(lockPrev) && !p[0].equals(lockHash)
                        && System.currentTimeMillis() - lockTime < 10_000;
                if (locked) return "NO";
                lockPrev = p[1];
                lockHash = p[0];
                lockTime = System.currentTimeMillis();
                return "YES";
            }
            case "/commit": synchronized (Node.class) {
                if (!extendsChain(body)) return "NO";
                chain.add(body);
                Files.write(file, chain);
                Set<String> done = keys(List.of(body));
                pool.removeIf(b -> done.contains(b.split(",")[0]));
                return "YES";
            }
            default: throw new IllegalArgumentException("Непознат адрес");
        }
    }

    static String seal() throws Exception {
        String block;
        synchronized (Node.class) {
            if (pool.isEmpty()) return "Няма чакащи бюлетини";
            // подреждане по случаен ключ: редът на гласуване не се пази
            String ballots = String.join("|", pool.stream().sorted().toList());
            block = Common.sha(tip() + " " + ballots) + " " + tip() + " " + ballots;
        }
        int yes = 0;
        for (int p : PORTS) if ("YES".equals(Common.call(url(p, "/vote"), block))) yes++;
        if (yes < QUORUM) return "Няма кворум: " + yes + " от 4";
        for (int p : PORTS) Common.call(url(p, "/commit"), block);
        return "Блокът е приет с " + yes + " гласа";
    }

    /** Приема верига, която поне два други възела споделят. */
    static void sync() throws Exception {
        Map<String, Integer> count = new HashMap<>();
        for (int p : PORTS) {
            if (p == port) continue;
            String c = Common.call(url(p, "/chain"), null);
            if (c != null && !c.isEmpty()) count.merge(c, 1, Integer::sum);
        }
        for (var entry : count.entrySet()) {
            if (entry.getValue() < 2) continue;
            List<String> other = new ArrayList<>(List.of(entry.getKey().split("\n")));
            synchronized (Node.class) {
                if (other.size() >= chain.size() && !other.equals(chain) && valid(other)) {
                    chain = other;
                    Files.write(file, chain);
                    Set<String> done = keys(chain);
                    pool.removeIf(b -> done.contains(b.split(",")[0]));
                }
            }
        }
    }
}
