package com.edupoliglota.central;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Regras sem Android: catálogo, versões e respostas dos servidores. Tudo aqui tem teste. */
final class Regras {
    private Regras() {}

    /** Um app do catálogo. */
    static final class App {
        String id, nome, descricao, cor, icone, pacote, fonte, endereco, arquivo;
        List<String> certificados = Collections.emptyList(), certificadosAndroid8 = Collections.emptyList();

        /** Quem pode assinar o app. O Android 8 não conhece troca de chave: nele vale a antiga. */
        List<String> certificadosPara(int sdk) {
            return sdk < 28 && !certificadosAndroid8.isEmpty() ? certificadosAndroid8 : certificados;
        }
    }

    /** A versão mais nova publicada de um app. */
    static final class Versao {
        String versao = "", url = "", notas = "", data = "", sha256 = "";
        long tamanho;

        JSONObject json() throws JSONException {
            return new JSONObject().put("versao", versao).put("url", url).put("notas", notas)
                    .put("data", data).put("sha256", sha256).put("tamanho", tamanho);
        }

        static Versao de(JSONObject j) {
            Versao v = new Versao();
            v.versao = j.optString("versao");
            v.url = j.optString("url");
            v.notas = j.optString("notas");
            v.data = j.optString("data");
            v.sha256 = j.optString("sha256");
            v.tamanho = j.optLong("tamanho");
            return v;
        }
    }

    /** Lê o catálogo. Uma entrada incompleta é ignorada, sem derrubar as outras. */
    static List<App> catalogo(String texto) throws JSONException {
        JSONObject raiz = new JSONObject(texto);
        if (raiz.getInt("formato") != 1) throw new JSONException("formato desconhecido");
        JSONArray lista = raiz.getJSONArray("apps");
        List<App> apps = new ArrayList<>();
        for (int i = 0; i < lista.length(); i++) {
            JSONObject j = lista.optJSONObject(i);
            if (j == null) continue;
            App a = new App();
            a.id = j.optString("id");
            a.nome = j.optString("nome");
            a.descricao = j.optString("descricao");
            a.cor = j.optString("cor").matches("#[0-9A-Fa-f]{6}") ? j.optString("cor") : "#2B44D6";
            a.icone = j.optString("icone").startsWith("data:image/png;base64,") ? j.optString("icone") : "";
            a.pacote = j.optString("pacote");
            a.fonte = j.optString("fonte");
            a.endereco = j.optString("endereco");
            a.arquivo = j.optString("arquivo").matches("[\\w.{}-]+\\.apk") ? j.optString("arquivo") : "";
            a.certificados = textos(j.optJSONArray("certificados"));
            a.certificadosAndroid8 = textos(j.optJSONArray("certificadosAndroid8"));
            boolean fonteOk = a.fonte.equals("github") ? a.endereco.matches("[\\w.-]+/[\\w.-]+")
                    : a.fonte.equals("site") && a.endereco.startsWith("https://") && a.endereco.endsWith("/");
            // O id vira nome de arquivo; o certificado é a garantia de que o APK é do dono do app.
            if (a.id.matches("[a-z0-9-]+") && !a.nome.isEmpty() && a.pacote.matches("[\\w.]+")
                    && fonteOk && !a.certificados.isEmpty()) apps.add(a);
        }
        if (apps.isEmpty()) throw new JSONException("catálogo vazio");
        return apps;
    }

    private static List<String> textos(JSONArray c) {
        List<String> r = new ArrayList<>();
        for (int k = 0; c != null && k < c.length(); k++) r.add(c.optString(k).toLowerCase());
        return r;
    }

    static String enderecoDaVersao(App a) {
        return a.fonte.equals("github")
                ? "https://api.github.com/repos/" + a.endereco + "/releases/latest"
                : a.endereco + "version.json";
    }

    static Versao versao(App a, String resposta) throws JSONException {
        JSONObject j = new JSONObject(resposta);
        return a.fonte.equals("github") ? doGithub(j) : doSite(a, j);
    }

    private static Versao doGithub(JSONObject j) throws JSONException {
        Versao v = new Versao();
        v.versao = numero(j.getString("tag_name"));
        v.data = j.optString("published_at");
        String corpo = j.isNull("body") ? "" : j.optString("body").trim();
        // O fluxo do Syntaxa grava "Versão X" quando não há notas: isso não é novidade nenhuma.
        v.notas = corpo.equals("Versão " + v.versao) ? "" : corpo;
        JSONArray arquivos = j.getJSONArray("assets");
        for (int i = 0; i < arquivos.length(); i++) {
            JSONObject f = arquivos.getJSONObject(i);
            if (!f.optString("name").endsWith(".apk")) continue;
            v.url = f.getString("browser_download_url");
            v.tamanho = f.optLong("size");
            String d = f.isNull("digest") ? "" : f.optString("digest");
            if (d.startsWith("sha256:")) v.sha256 = d.substring(7).toLowerCase();
            return exigir(v);
        }
        throw new JSONException("release sem APK");
    }

    /**
     * Caminho alternativo para quando a API do GitHub recusa (ela limita consultas por endereço de internet, e
     * as redes móveis dividem o mesmo endereço entre muita gente): a página releases/latest leva à da última
     * tag, e o nome do APK vem do catálogo. Sem tamanho nem notas.
     */
    static Versao versaoPelaPagina(App a, String destino) throws JSONException {
        int i = destino.indexOf("/releases/tag/");
        if (a.arquivo.isEmpty() || i < 0) throw new JSONException("sem release");
        String tag = destino.substring(i + 14);
        Versao v = new Versao();
        v.versao = numero(tag);
        v.url = "https://github.com/" + a.endereco + "/releases/download/" + tag + "/" + a.arquivo.replace("{versao}", v.versao);
        return v;
    }

    /** O version.json do Declina: {tag, builtAt, sizeMb} e, nos novos, {sizeBytes, sha256, notes}. */
    private static Versao doSite(App a, JSONObject j) throws JSONException {
        Versao v = new Versao();
        v.versao = numero(j.getString("tag"));
        v.data = j.optString("builtAt");
        v.notas = j.optString("notes").trim();
        v.tamanho = j.has("sizeBytes") ? j.optLong("sizeBytes") : j.optLong("sizeMb") * 1_000_000;
        v.sha256 = j.optString("sha256").toLowerCase();
        v.url = a.endereco + j.optString("file", a.id + ".apk");
        return exigir(v);
    }

    private static Versao exigir(Versao v) throws JSONException {
        if (!v.url.startsWith("https://")) throw new JSONException("endereço sem https");
        return v;
    }

    private static String numero(String tag) throws JSONException {
        String n = tag.replaceFirst("^[vV]", "");
        if (!n.matches("\\d+\\.\\d+\\.\\d+")) throw new JSONException("versão inválida: " + tag);
        return n;
    }

    /** Negativo se a é mais antiga que b. Compara número a número: 1.10.0 é maior que 1.9.0. */
    static int comparar(String a, String b) {
        String[] x = a.replaceFirst("^[vV]", "").split("[.+-]"), y = b.replaceFirst("^[vV]", "").split("[.+-]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int c = Integer.compare(inteiro(x, i), inteiro(y, i));
            if (c != 0) return c;
        }
        return 0;
    }

    private static int inteiro(String[] p, int i) {
        try {
            return i < p.length ? Integer.parseInt(p[i]) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** O que o botão do app faz. instalada é null quando o app não está no aparelho. */
    static String acao(String instalada, Versao nova) {
        if (instalada == null) return nova == null ? "indisponivel" : "instalar";
        return nova != null && comparar(instalada, nova.versao) < 0 ? "atualizar" : "abrir";
    }
}
