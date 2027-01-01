import java.math.BigInteger;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.*;

/** Избирателна комисия: проверява кой си и подписва на сляпо. Не вижда бюлетината. */
public class Authority {
    public static void main(String[] args) throws Exception {
        Files.createDirectories(Path.of("data"));
        Path keyFile = Path.of("data/authority.key"), issuedFile = Path.of("data/issued.txt");
        KeyFactory factory = KeyFactory.getInstance("RSA");
        if (!Files.exists(keyFile)) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            Files.write(keyFile, g.generateKeyPair().getPrivate().getEncoded());
        }
        RSAPrivateCrtKey key = (RSAPrivateCrtKey) factory.generatePrivate(
                new PKCS8EncodedKeySpec(Files.readAllBytes(keyFile)));
        BigInteger n = key.getModulus();

        Map<String, String> voters = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("voters.txt"))) {
            String[] p = line.trim().split("\\s+");
            if (p.length == 2) voters.put(p[0], p[1]);
        }
        Map<String, String> issued = new HashMap<>();   // избирател -> заслепена стойност
        if (Files.exists(issuedFile))
            for (String line : Files.readAllLines(issuedFile)) {
                String[] p = line.split(" ");
                issued.put(p[0], p[1]);
            }

        Object lock = new Object();
        Common.serve(8000, (path, body) -> {
            if (path.equals("/key")) return n.toString(16) + " " + key.getPublicExponent().toString(16);
            if (path.equals("/issued")) synchronized (lock) { return "" + issued.size(); }
            if (!path.equals("/sign")) throw new IllegalArgumentException("Непознат адрес");
            String[] p = body.split(",");
            if (p.length != 3 || !p[1].equals(voters.get(p[0])))
                throw new IllegalArgumentException("Грешен номер или код");
            BigInteger blinded = new BigInteger(p[2], 16);
            synchronized (lock) {
                String old = issued.get(p[0]);
                // повторение на същата заявка е позволено, нова бюлетина - не
                if (old != null && !old.equals(p[2]))
                    throw new IllegalArgumentException("Вече сте гласували! Не можете повече от един път");
                if (old == null) {
                    Files.writeString(issuedFile, p[0] + " " + p[2] + "\n",
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    issued.put(p[0], p[2]);
                }
            }
            return blinded.modPow(key.getPrivateExponent(), n).toString(16);
        });
        System.out.println("Комисия на порт 8000");
    }
}
