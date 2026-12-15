package com.edupoliglota.central;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** O estado da central e tudo o que ela faz: verificar, baixar, conferir e instalar. */
final class Central {
    static final String PROPRIO = "com.edupoliglota.central";
    static final String CATALOGO = "https://raw.githubusercontent.com/edu-poliglota/central-edu/main/app/src/main/assets/catalogo.json";
    private static final String CANAL = "versoes";
    private static final int JOB_VERIFICAR = 1, JOB_ATUALIZAR = 2;

    private static Central unica;

    static synchronized Central get(Context c) {
        if (unica == null) unica = new Central(c.getApplicationContext());
        return unica;
    }

    /** O andamento de uma instalação. fase: baixando, conferindo, confirmando, instalando ou "" (parada). */
    private static final class Andamento {
        String fase = "", erro = "";
        int pct;
        /** A sessão do instalador do Android e a janela de confirmação dela, para reabrir se a pessoa sair. */
        int sessao;
        Intent janela;
        volatile boolean cancelar;
    }

    final Context ctx;
    private final SharedPreferences prefs;
    private final ExecutorService consultas = Executors.newSingleThreadExecutor();
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private final Map<String, Andamento> andamentos = new HashMap<>();
    private List<Regras.App> apps;
    private boolean verificando;
    private String erroGeral = "";
    private volatile Runnable ouvinte;

    private Central(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("central", Context.MODE_PRIVATE);
        try {
            apps = Regras.catalogo(asset("catalogo.json"));
            // O catálogo salvo só vale para a versão da central que o salvou: ao atualizar, vale o embutido.
            if (prefs.getString("catalogoDe", "").equals(BuildConfig.VERSION_NAME))
                apps = Regras.catalogo(prefs.getString("catalogo", ""));
        } catch (IOException | JSONException e) {
            Log.w("Central", "catálogo salvo", e);
            if (apps == null) apps = new ArrayList<>();
        }
        NotificationChannel canal = new NotificationChannel(CANAL, "Versões novas", NotificationManager.IMPORTANCE_DEFAULT);
        c.getSystemService(NotificationManager.class).createNotificationChannel(canal);
    }

    // ---------- Estado mostrado na tela ----------

    void ouvir(Runnable r) {
        ouvinte = r;
    }

    private void mudou() {
        Runnable r = ouvinte;
        if (r != null) r.run();
    }

    synchronized JSONObject estado() throws JSONException {
        JSONArray lista = new JSONArray();
        for (Regras.App a : apps) {
            Regras.Versao v = ultima(a);
            String instalada = instalada(a);
            Andamento n = andamento(a.id);
            JSONObject j = new JSONObject().put("id", a.id).put("nome", a.nome).put("descricao", a.descricao)
                    .put("cor", a.cor).put("icone", a.icone).put("propria", a.pacote.equals(PROPRIO))
                    .put("instalada", instalada == null ? "" : instalada)
                    .put("acao", Regras.acao(instalada, v))
                    .put("fase", n.fase).put("pct", n.pct).put("erro", n.erro);
            if (v != null) j.put("nova", v.versao).put("tamanho", v.tamanho).put("data", v.data).put("notas", v.notas);
            lista.put(j);
        }
        return new JSONObject().put("apps", lista).put("verificando", verificando).put("erro", erroGeral)
                .put("verificadoEm", prefs.getLong("verificadoEm", 0)).put("versao", BuildConfig.VERSION_NAME)
                .put("permissao", podeInstalar()).put("silencioso", Build.VERSION.SDK_INT >= 31)
                .put("dadosMoveis", dadosMoveis())
                .put("avisar", config("avisar")).put("sozinho", config("sozinho")).put("wifi", config("wifi"));
    }

    boolean config(String chave) {
        return prefs.getBoolean(chave, true);
    }

    void configurar(String chave, boolean valor) {
        if (!chave.equals("avisar") && !chave.equals("sozinho") && !chave.equals("wifi")) return;
        prefs.edit().putBoolean(chave, valor).apply();
        agendar(true);
        mudou();
    }

    private Andamento andamento(String id) {
        Andamento n = andamentos.get(id);
        if (n == null) andamentos.put(id, n = new Andamento());
        return n;
    }

    private synchronized void fase(String id, String fase, int pct, String erro) {
        Andamento n = andamento(id);
        n.fase = fase;
        n.pct = pct;
        n.erro = erro;
    }

    private Regras.Versao ultima(Regras.App a) {
        try {
            String s = prefs.getString("v:" + a.id, null);
            return s == null ? null : Regras.Versao.de(new JSONObject(s));
        } catch (JSONException e) {
            return null;
        }
    }

    private synchronized Regras.App app(String id) {
        for (Regras.App a : apps) if (a.id.equals(id)) return a;
        return null;
    }

    private synchronized List<Regras.App> copiaDosApps() {
        return new ArrayList<>(apps);
    }

    private String instalada(Regras.App a) {
        try {
            PackageInfo p = ctx.getPackageManager().getPackageInfo(a.pacote, 0);
            return p.versionName == null ? "0" : p.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    Intent abertura(String id) {
        Regras.App a = app(id);
        return a == null ? null : ctx.getPackageManager().getLaunchIntentForPackage(a.pacote);
    }

    boolean podeInstalar() {
        return ctx.getPackageManager().canRequestPackageInstalls();
    }

    private boolean dadosMoveis() {
        return ctx.getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
    }

    // ---------- Verificar ----------

    /** Ao abrir: só consulta de novo se a última verificação completa tem mais de 10 minutos. */
    void verificarAoAbrir() {
        long passou = System.currentTimeMillis() - prefs.getLong("completaEm", 0);
        if (passou < 0 || passou > 10 * 60_000) verificar();
    }

    void verificar() {
        synchronized (this) {
            if (verificando) return;
            verificando = true;
        }
        mudou();
        consultas.execute(new Runnable() {
            @Override public void run() {
                try {
                    consultar();
                } finally {
                    synchronized (Central.this) {
                        verificando = false;
                    }
                    mudou();
                }
            }
        });
    }

    /** A internet voltou com a tela aberta: refaz a verificação que tinha falhado. */
    void conexaoVoltou() {
        synchronized (this) {
            if (erroGeral.isEmpty()) return;
        }
        verificar();
    }

    /** Consulta o catálogo e a versão de cada app. O que falhar continua como estava. */
    void consultar() {
        try {
            String texto = Rede.texto(CATALOGO);
            List<Regras.App> novos = Regras.catalogo(texto);
            synchronized (this) {
                apps = novos;
            }
            prefs.edit().putString("catalogo", texto).putString("catalogoDe", BuildConfig.VERSION_NAME).apply();
        } catch (IOException | JSONException e) {
            Log.w("Central", "catálogo", e);
        }
        List<String> falhas = new ArrayList<>();
        List<Regras.App> lista = copiaDosApps();
        for (Regras.App a : lista) {
            try {
                Regras.Versao v = publicada(a);
                prefs.edit().putString("v:" + a.id, v.json().toString()).apply();
            } catch (IOException | JSONException e) {
                Log.w("Central", a.id, e);
                falhas.add(a.nome);
            }
        }
        synchronized (this) {
            if (falhas.isEmpty()) erroGeral = "";
            else if (falhas.size() == lista.size()) erroGeral = "Não foi possível verificar agora. Confira a internet e tente de novo.";
            else erroGeral = "Não foi possível verificar: " + android.text.TextUtils.join(", ", falhas) + ".";
        }
        if (falhas.isEmpty()) prefs.edit().putLong("completaEm", System.currentTimeMillis()).apply();
        if (falhas.size() < lista.size()) prefs.edit().putLong("verificadoEm", System.currentTimeMillis()).apply();
    }

    private Regras.Versao publicada(Regras.App a) throws IOException, JSONException {
        try {
            return Regras.versao(a, Rede.texto(Regras.enderecoDaVersao(a)));
        } catch (IOException e) {
            if (!a.fonte.equals("github") || a.arquivo.isEmpty()) throw e;
            Regras.Versao v = Regras.versaoPelaPagina(a, Rede.destino("https://github.com/" + a.endereco + "/releases/latest"));
            Regras.Versao salva = ultima(a);
            // Se é a que já se conhecia, a salva tem também as notas e o tamanho.
            return salva != null && salva.versao.equals(v.versao) ? salva : v;
        }
    }

    // ---------- Baixar e instalar ----------

    void instalar(final String id) {
        final Regras.App a = app(id);
        final Regras.Versao v = a == null ? null : ultima(a);
        if (v == null) return;
        Intent janela = null;
        synchronized (this) {
            Andamento n = andamento(id);
            if (n.fase.equals("confirmando") && n.janela != null
                    && ctx.getPackageManager().getPackageInstaller().getSessionInfo(n.sessao) != null) janela = n.janela;
        }
        if (janela != null) {
            // Quem saiu da janela do Android volta para a mesma, sem baixar nem criar outra sessão.
            ctx.startActivity(new Intent(janela).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return;
        }
        synchronized (this) {
            Andamento n = andamento(id);
            if (!n.fase.isEmpty() && !n.fase.equals("confirmando")) return;
            n.fase = "baixando";
            n.pct = 0;
            n.erro = "";
            n.cancelar = false;
        }
        mudou();
        downloads.execute(new Runnable() {
            @Override public void run() {
                baixarEInstalar(a, v, false);
            }
        });
    }

    void cancelar(String id) {
        synchronized (this) {
            andamento(id).cancelar = true;
        }
    }

    private void baixarEInstalar(final Regras.App a, final Regras.Versao v, boolean sozinho) {
        try {
            final Andamento n;
            synchronized (this) {
                n = andamento(a.id);
            }
            File apk = new File(pasta(), a.id + "-" + v.versao + ".apk");
            limpar(a.id, apk);
            if (!apk.exists()) {
                String resumo = Rede.baixar(v.url, apk, v.tamanho, new Rede.Progresso() {
                    @Override public boolean andou(long feito, long total) {
                        int pct = total > 0 ? (int) Math.min(100, feito * 100 / total) : 0;
                        if (pct != n.pct) {
                            fase(a.id, "baixando", pct, "");
                            mudou();
                        }
                        return !n.cancelar;
                    }
                });
                if (!v.sha256.isEmpty() && !v.sha256.equals(resumo)) {
                    apk.delete();
                    throw new Recusado("O arquivo baixado veio diferente do publicado. Tente de novo.");
                }
            }
            fase(a.id, "conferindo", 100, "");
            mudou();
            try {
                conferir(a, apk);
            } catch (Recusado | IOException e) {
                apk.delete();
                throw e;
            }
            fase(a.id, "instalando", 100, "");
            mudou();
            entregar(a, v, apk, sozinho);
        } catch (Rede.Cancelado e) {
            fase(a.id, "", 0, "");
        } catch (Recusado e) {
            fase(a.id, "", 0, e.getMessage());
        } catch (IOException | RuntimeException e) {
            Log.w("Central", a.id, e);
            fase(a.id, "", 0, pasta().getUsableSpace() < v.tamanho * 2
                    ? "Falta espaço no aparelho para baixar." : "O download falhou. Confira a internet e tente de novo.");
        }
        mudou();
    }

    private static final class Recusado extends Exception {
        Recusado(String m) {
            super(m);
        }
    }

    /** Só segue se o APK for o app certo e assinado por quem o catálogo diz. */
    private void conferir(Regras.App a, File apk) throws Recusado, IOException {
        PackageInfo p = ctx.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
        if (p == null || !a.pacote.equals(p.packageName))
            throw new Recusado("O arquivo baixado não é o " + a.nome + ". Nada foi instalado.");
        Set<String> donos = AssinaturaApk.certificados(apk, Build.VERSION.SDK_INT);
        if (donos.isEmpty() || !a.certificadosPara(Build.VERSION.SDK_INT).containsAll(donos))
            throw new Recusado("A assinatura do arquivo não é a do " + a.nome + ". Nada foi instalado.");
    }

    private void entregar(Regras.App a, Regras.Versao v, File apk, boolean sozinho) throws IOException {
        PackageInstaller instalador = ctx.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo s : instalador.getMySessions())
            if (a.pacote.equals(s.getAppPackageName())) instalador.abandonSession(s.getSessionId());
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(a.pacote);
        p.setSize(apk.length());
        // O Android só dispensa a confirmação se a própria central instalou a versão atual.
        if (Build.VERSION.SDK_INT >= 31)
            p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        int id = instalador.createSession(p);
        synchronized (this) {
            Andamento n = andamento(a.id);
            n.sessao = id;
            n.janela = null;
        }
        boolean entregue = false;
        try (PackageInstaller.Session s = instalador.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("app.apk", 0, apk.length())) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
                s.fsync(out);
            }
            Intent volta = new Intent(ctx, Resultado.class).putExtra("id", a.id).putExtra("versao", v.versao)
                    .putExtra("sozinho", sozinho);
            int mutavel = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
            s.commit(PendingIntent.getBroadcast(ctx, id, volta, PendingIntent.FLAG_UPDATE_CURRENT | mutavel).getIntentSender());
            entregue = true;
        } finally {
            if (!entregue) instalador.abandonSession(id);
        }
    }

    /** Resposta do instalador do Android. */
    void resultado(Intent i) {
        String id = i.getStringExtra("id"), versao = i.getStringExtra("versao");
        boolean sozinho = i.getBooleanExtra("sozinho", false);
        Regras.App a = app(id);
        if (a == null) return;
        int sessao = i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, 0);
        synchronized (this) {
            // Resposta de uma tentativa que já foi trocada por outra.
            int atual = andamento(id).sessao;
            if (atual != 0 && sessao != 0 && sessao != atual) return;
        }
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        Log.i("Central", id + " " + versao + (sozinho ? " em segundo plano" : "") + ": resposta " + status);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            if (sozinho) {
                fase(id, "", 0, "");
                avisar(id.hashCode(), a.nome + " " + versao + " está pronto", "Toque para confirmar a atualização.");
            } else {
                fase(id, "confirmando", 100, "");
                @SuppressWarnings("deprecation") Intent janela = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (janela != null) {
                    synchronized (this) {
                        Andamento n = andamento(id);
                        n.sessao = sessao;
                        n.janela = janela;
                    }
                    // CLEAR_TASK fecha uma janela esquecida de outra tentativa, que viria para a frente no lugar desta.
                    ctx.startActivity(new Intent(janela).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            limpar(id, null);
            fase(id, "", 0, "");
            if (sozinho) avisar(id.hashCode(), a.nome + " foi atualizado", "Agora na versão " + versao + ".");
        } else {
            Log.w("Central", id + " " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            fase(id, "", 0, sozinho ? "" : motivo(status, a.nome));
        }
        mudou();
    }

    private static String motivo(int status, String nome) {
        switch (status) {
            case PackageInstaller.STATUS_FAILURE_ABORTED:
                return "Instalação cancelada.";
            case PackageInstaller.STATUS_FAILURE_STORAGE:
                return "Falta espaço no aparelho para instalar.";
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:
                return "Esta versão do " + nome + " não funciona neste aparelho.";
            case PackageInstaller.STATUS_FAILURE_CONFLICT:
                return "O " + nome + " instalado tem outra assinatura. Para trocar, é preciso desinstalar antes, "
                        + "o que apaga os dados salvos só no aparelho.";
            case PackageInstaller.STATUS_FAILURE_BLOCKED:
                return "O aparelho bloqueou a instalação.";
            default:
                return "O Android não concluiu a instalação. Tente de novo.";
        }
    }

    private File pasta() {
        File d = new File(ctx.getCacheDir(), "apks");
        d.mkdirs();
        return d;
    }

    /** Apaga os APKs do app, menos o que será usado. */
    private void limpar(String id, File menos) {
        File[] lista = pasta().listFiles();
        if (lista == null) return;
        for (File f : lista)
            if (f.getName().matches(java.util.regex.Pattern.quote(id) + "-\\d.*") && !f.equals(menos)) f.delete();
    }

    // ---------- Segundo plano ----------

    /** Uma verificação por dia e, se ligado, uma atualização por dia com o aparelho parado. */
    void agendar(boolean refazer) {
        JobScheduler agenda = ctx.getSystemService(JobScheduler.class);
        ComponentName servico = new ComponentName(ctx, Tarefas.class);
        long dia = 24 * 60 * 60 * 1000L;
        if (!config("avisar")) agenda.cancel(JOB_VERIFICAR);
        else if (refazer || agenda.getPendingJob(JOB_VERIFICAR) == null)
            agenda.schedule(new JobInfo.Builder(JOB_VERIFICAR, servico).setPeriodic(dia).setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
        if (!config("sozinho") || Build.VERSION.SDK_INT < 31) agenda.cancel(JOB_ATUALIZAR);
        else if (refazer || agenda.getPendingJob(JOB_ATUALIZAR) == null)
            // Aparelho parado: atualizar fecha o app, e ninguém quer isso no meio de um exercício.
            agenda.schedule(new JobInfo.Builder(JOB_ATUALIZAR, servico).setPeriodic(dia).setPersisted(true)
                    .setRequiresDeviceIdle(true)
                    .setRequiredNetworkType(config("wifi") ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY).build());
    }

    void executarTarefa(int job) {
        consultar();
        for (final Regras.App a : copiaDosApps()) {
            Regras.Versao v = ultima(a);
            if (!Regras.acao(instalada(a), v).equals("atualizar")) continue;
            boolean sozinha = config("sozinho") && podeInstalar() && instaladoPelaCentral(a);
            if (job == JOB_ATUALIZAR && sozinha) {
                synchronized (this) {
                    Andamento n = andamento(a.id);
                    if (!n.fase.isEmpty()) continue;
                    n.fase = "baixando";
                    n.cancelar = false;
                }
                baixarEInstalar(a, v, true);
            } else if (job == JOB_VERIFICAR && !sozinha && !prefs.getString("avisado:" + a.id, "").equals(v.versao)) {
                // Um aviso por versão.
                prefs.edit().putString("avisado:" + a.id, v.versao).apply();
                avisar(a.id.hashCode(), a.nome + " " + v.versao + " disponível", "Toque para atualizar.");
            }
        }
        mudou();
    }

    void pararTarefa() {
        synchronized (this) {
            for (Andamento n : andamentos.values()) n.cancelar = true;
        }
    }

    private boolean instaladoPelaCentral(Regras.App a) {
        if (Build.VERSION.SDK_INT < 31) return false;
        if (a.pacote.equals(PROPRIO)) return true;
        try {
            return PROPRIO.equals(ctx.getPackageManager().getInstallSourceInfo(a.pacote).getInstallingPackageName());
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void avisar(int id, String titulo, String texto) {
        if (!config("avisar")) return;
        PendingIntent abrir = PendingIntent.getActivity(ctx, 0, new Intent(ctx, Tela.class).putExtra("apps", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        // Sem a permissão de notificações, o Android simplesmente não mostra.
        ctx.getSystemService(NotificationManager.class).notify(id, new Notification.Builder(ctx, CANAL)
                .setSmallIcon(R.drawable.ic_aviso).setColor(0xFF2B44D6).setContentTitle(titulo).setContentText(texto)
                .setContentIntent(abrir).setAutoCancel(true).build());
    }

    private String asset(String nome) throws IOException {
        try (InputStream in = ctx.getAssets().open(nome)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return out.toString("UTF-8");
        }
    }
}
