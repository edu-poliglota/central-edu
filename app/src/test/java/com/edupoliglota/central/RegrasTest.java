package com.edupoliglota.central;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONException;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class RegrasTest {
    private static Regras.App app(String fonte, String endereco) {
        Regras.App a = new Regras.App();
        a.id = "declina";
        a.fonte = fonte;
        a.endereco = endereco;
        return a;
    }

    private static Regras.Versao versao(String v) {
        Regras.Versao x = new Regras.Versao();
        x.versao = v;
        return x;
    }

    @Test public void comparaNumeroANumero() {
        assertTrue(Regras.comparar("1.9.0", "1.10.0") < 0);
        assertTrue(Regras.comparar("2.0.0", "1.99.99") > 0);
        assertEquals(0, Regras.comparar("v1.2.3", "1.2.3"));
        assertEquals(0, Regras.comparar("1.2", "1.2.0"));
    }

    @Test public void decideOBotao() {
        assertEquals("indisponivel", Regras.acao(null, null));
        assertEquals("instalar", Regras.acao(null, versao("1.0.0")));
        assertEquals("atualizar", Regras.acao("1.0.0", versao("1.0.1")));
        assertEquals("abrir", Regras.acao("1.0.1", versao("1.0.1")));
        assertEquals("abrir", Regras.acao("1.0.2", versao("1.0.1")));
        assertEquals("abrir", Regras.acao("1.0.0", null));
    }

    @Test public void leReleaseDoGithub() throws JSONException {
        Regras.Versao v = Regras.versao(app("github", "a/b"), "{\"tag_name\":\"v2.5.7\",\"published_at\":\"2026-12-12T21:17:03Z\","
                + "\"body\":\"Versão 2.5.7\",\"assets\":[{\"name\":\"notas.txt\",\"browser_download_url\":\"https://x/n\"},"
                + "{\"name\":\"Syntaxa-2.5.7.apk\",\"size\":107378201,\"digest\":\"sha256:ABcd\",\"browser_download_url\":\"https://x/s.apk\"}]}");
        assertEquals("2.5.7", v.versao);
        assertEquals("https://x/s.apk", v.url);
        assertEquals(107378201, v.tamanho);
        assertEquals("abcd", v.sha256);
        assertEquals("nota automática não é novidade", "", v.notas);
        assertEquals(v.url, Regras.Versao.de(v.json()).url);
    }

    @Test public void leVersionJsonAntigoENovo() throws JSONException {
        Regras.App a = app("site", "https://site/app/");
        Regras.Versao v = Regras.versao(a, "{\"version\":\"1.0.25\",\"tag\":\"v1.7.0\",\"builtAt\":\"2026-12-14T00:49:12Z\",\"sizeMb\":6}");
        assertEquals("1.7.0", v.versao);
        assertEquals("https://site/app/declina.apk", v.url);
        assertEquals(6_000_000, v.tamanho);
        assertEquals("", v.sha256);
        v = Regras.versao(a, "{\"tag\":\"v1.7.1\",\"sizeMb\":6,\"sizeBytes\":6200066,\"sha256\":\"ff\",\"notes\":\"- Uma\"}");
        assertEquals(6_200_066, v.tamanho);
        assertEquals("ff", v.sha256);
        assertEquals("- Uma", v.notas);
    }

    @Test public void achaAVersaoPelaPagina() throws Exception {
        for (Regras.App a : Regras.catalogo(new String(Files.readAllBytes(Paths.get("src/main/assets/catalogo.json")), "UTF-8"))) {
            if (!a.id.equals("syntaxa")) continue;
            Regras.Versao v = Regras.versaoPelaPagina(a, "https://github.com/edu-poliglota/syntaxa-releases/releases/tag/v2.5.7");
            assertEquals("2.5.7", v.versao);
            assertEquals("https://github.com/edu-poliglota/syntaxa-releases/releases/download/v2.5.7/Syntaxa-2.5.7.apk", v.url);
            try {
                Regras.versaoPelaPagina(a, "https://github.com/edu-poliglota/syntaxa-releases/releases");
                fail();
            } catch (JSONException esperado) {
                return;
            }
        }
        fail("sem syntaxa");
    }

    @Test public void recusaRespostasRuins() {
        String[] ruins = {"{}", "{\"tag_name\":\"ultima\",\"assets\":[]}", "{\"tag_name\":\"v1.0.0\",\"assets\":[]}",
                "{\"tag_name\":\"v1.0.0\",\"assets\":[{\"name\":\"a.apk\",\"browser_download_url\":\"http://x/a.apk\"}]}", "<html>"};
        for (String r : ruins) {
            try {
                Regras.versao(app("github", "a/b"), r);
                fail(r);
            } catch (JSONException esperado) {
                // certo
            }
        }
    }

    @Test public void catalogoEmbutidoEValido() throws Exception {
        String texto = new String(Files.readAllBytes(Paths.get("src/main/assets/catalogo.json")), "UTF-8");
        List<Regras.App> apps = Regras.catalogo(texto);
        assertEquals(texto.split("\"id\":").length - 1, apps.size());
        for (Regras.App a : apps) {
            assertTrue(a.icone.length() > 100);
            for (String c : a.certificados) assertTrue(c.matches("[0-9a-f]{64}"));
        }
    }

    @Test public void android8UsaAChaveAntiga() throws JSONException {
        Regras.App a = Regras.catalogo("{\"formato\":1,\"apps\":[{\"id\":\"a\",\"nome\":\"A\",\"pacote\":\"x.y\",\"fonte\":\"github\","
                + "\"endereco\":\"a/b\",\"certificados\":[\"NOVA\"],\"certificadosAndroid8\":[\"velha\"]}]}").get(0);
        assertEquals("velha", a.certificadosPara(27).get(0));
        assertEquals("nova", a.certificadosPara(28).get(0));
    }

    @Test public void catalogoIgnoraEntradaPerigosa() throws JSONException {
        String bom = "{\"id\":\"a\",\"nome\":\"A\",\"pacote\":\"x.y\",\"fonte\":\"github\",\"endereco\":\"a/b\",\"certificados\":[\"aa\"]}";
        String ruins = bom.replace("\"id\":\"a\"", "\"id\":\"../a\"") + "," + bom.replace("[\"aa\"]", "[]") + ","
                + bom.replace("\"github\"", "\"site\"").replace("a/b", "http://x/");
        assertEquals(1, Regras.catalogo("{\"formato\":1,\"apps\":[" + ruins + "," + bom + "]}").size());
    }
}
