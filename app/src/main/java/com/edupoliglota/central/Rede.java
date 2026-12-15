package com.edupoliglota.central;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** Consultas e downloads, só por https. */
final class Rede {
    interface Progresso {
        /** Devolve false para cancelar. */
        boolean andou(long feito, long total);
    }

    static final class Cancelado extends IOException {}

    private Rede() {}

    static String texto(String url) throws IOException {
        HttpURLConnection c = abrir(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                if (out.size() > 4 << 20) throw new IOException("resposta grande demais");
            }
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** Para onde o endereço redireciona, sem ir até lá. */
    static String destino(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setRequestProperty("User-Agent", "CentralEdu");
            String para = c.getHeaderField("Location");
            if (para == null) throw new IOException("resposta " + c.getResponseCode());
            return para;
        } finally {
            c.disconnect();
        }
    }

    /** Baixa para um arquivo temporário e só troca o nome no fim. Devolve o SHA-256 do conteúdo. */
    static String baixar(String url, File destino, long esperado, Progresso p) throws IOException {
        HttpURLConnection c = abrir(url);
        File parcial = new File(destino.getPath() + ".parcial");
        MessageDigest resumo = AssinaturaApk.sha256();
        long feito = 0;
        boolean pronto = false;
        try {
            long declarado = c.getContentLengthLong(), total = declarado > 0 ? declarado : esperado;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(parcial)) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n);
                    resumo.update(b, 0, n);
                    feito += n;
                    if (!p.andou(feito, total)) throw new Cancelado();
                }
            }
            if (declarado > 0 && feito != declarado) throw new IOException("download incompleto");
            if (!parcial.renameTo(destino)) throw new IOException("não foi possível salvar");
            pronto = true;
            return AssinaturaApk.hex(resumo.digest());
        } finally {
            c.disconnect();
            if (!pronto) parcial.delete();
        }
    }

    private static HttpURLConnection abrir(String url) throws IOException {
        for (int saltos = 0; saltos < 6; saltos++) {
            if (!url.startsWith("https://")) throw new IOException("endereço sem https");
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15_000);
            c.setReadTimeout(30_000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "CentralEdu");
            c.setRequestProperty("Accept-Encoding", "identity");
            int r = c.getResponseCode();
            if (r == 200) return c;
            String para = c.getHeaderField("Location");
            c.disconnect();
            if (r < 300 || r > 399 || para == null) throw new IOException("resposta " + r);
            url = new URL(new URL(url), para).toString();
        }
        throw new IOException("redirecionamentos demais");
    }
}
