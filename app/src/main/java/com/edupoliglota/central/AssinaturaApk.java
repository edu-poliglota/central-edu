package com.edupoliglota.central;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Lê os certificados declarados no bloco de assinatura do APK (esquemas v2, v3 e v3.1).
 * A validade da assinatura quem confere é o Android, ao instalar; aqui só se descobre de quem ela é,
 * para recusar, já na primeira instalação, um APK que não seja do dono do app.
 */
final class AssinaturaApk {
    private static final int V2 = 0x7109871a, V3 = 0xf05368c0, V31 = 0x1b93ad61;

    private AssinaturaApk() {}

    /**
     * SHA-256 (hexadecimal) dos certificados que o Android da versão dada usa: ele vale-se do esquema mais
     * novo que conhece, e um app que trocou de chave tem a nova no v3 e a antiga no v2.
     * Vazio se não houver assinatura v2 ou mais nova.
     */
    static Set<String> certificados(File apk, int sdk) throws IOException {
        Set<String> achados = new LinkedHashSet<>(), v2 = new LinkedHashSet<>(), v3 = new LinkedHashSet<>(), v31 = new LinkedHashSet<>();
        try (RandomAccessFile f = new RandomAccessFile(apk, "r")) {
            int n = (int) Math.min(f.length(), 22 + 65535);
            ByteBuffer fim = ler(f, f.length() - n, n);
            int p = n - 22;
            while (p >= 0 && fim.getInt(p) != 0x06054b50) p--;
            if (p < 0) throw new IOException("não é um APK");
            long diretorio = fim.getInt(p + 16) & 0xffffffffL;
            if (diretorio < 32) return achados;
            ByteBuffer rodape = ler(f, diretorio - 24, 24);
            if (rodape.getLong(8) != 0x20676953204b5041L || rodape.getLong(16) != 0x3234206b636f6c42L) return achados;
            long tamanho = rodape.getLong(0);
            if (tamanho < 24 || tamanho > 32 << 20 || diretorio - tamanho < 0) throw new IOException("assinatura inválida");
            ByteBuffer pares = ler(f, diretorio - tamanho, (int) tamanho - 24);
            while (pares.remaining() >= 12) {
                long t = pares.getLong();
                if (t < 4 || t > pares.remaining()) throw new IOException("assinatura inválida");
                ByteBuffer par = fatia(pares, (int) t);
                int id = par.getInt();
                if (id == V2) assinantes(par, v2);
                else if (id == V3) assinantes(par, v3);
                else if (id == V31) assinantes(par, v31);
            }
            achados = sdk >= 33 && !v31.isEmpty() ? v31 : sdk >= 28 && !v3.isEmpty() ? v3 : v2;
        } catch (RuntimeException e) {
            throw new IOException("assinatura inválida", e);
        }
        return achados;
    }

    private static void assinantes(ByteBuffer bloco, Set<String> achados) {
        ByteBuffer lista = prefixado(bloco);
        while (lista.hasRemaining()) {
            ByteBuffer dados = prefixado(prefixado(lista));
            prefixado(dados); // resumos do conteúdo
            ByteBuffer certs = prefixado(dados);
            // O primeiro é o de quem assinou; os outros, se houver, completam a cadeia.
            ByteBuffer c = prefixado(certs);
            byte[] der = new byte[c.remaining()];
            c.get(der);
            achados.add(hex(sha256().digest(der)));
        }
    }

    private static ByteBuffer prefixado(ByteBuffer b) {
        return fatia(b, b.getInt());
    }

    private static ByteBuffer fatia(ByteBuffer b, int n) {
        if (n < 0 || n > b.remaining()) throw new IllegalArgumentException();
        ByteBuffer s = b.slice().order(ByteOrder.LITTLE_ENDIAN);
        s.limit(n);
        b.position(b.position() + n);
        return s;
    }

    private static ByteBuffer ler(RandomAccessFile f, long de, int n) throws IOException {
        byte[] b = new byte[n];
        f.seek(de);
        f.readFully(b);
        return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
    }

    static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }
}
