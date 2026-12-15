package com.edupoliglota.central;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Insets;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONException;

/** A única tela: mostra a página de assets/ e faz a ponte com a Central. A página nunca carrega nada da internet. */
public final class Tela extends Activity {
    private WebView web;
    private Central central;
    private SharedPreferences prefs;
    private boolean pronta, abrirApps;
    private String margens = "0,0";
    private ConnectivityManager.NetworkCallback conexao;

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle salvo) {
        super.onCreate(salvo);
        central = Central.get(this);
        prefs = getSharedPreferences("tela", MODE_PRIVATE);
        abrirApps = salvo != null || getIntent().getBooleanExtra("apps", false) || pendente() != null;
        web = new WebView(this);
        web.setBackgroundColor(0xFFF5F6FA);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setAllowContentAccess(false);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Ponte(), "Nativo");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return true;
            }
        });
        // Do Android 15 em diante a página fica por baixo das barras do sistema e recebe as margens delas.
        web.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @SuppressWarnings("deprecation")
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets w) {
                int cima, baixo;
                if (Build.VERSION.SDK_INT >= 30) {
                    Insets i = w.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    cima = i.top;
                    baixo = i.bottom;
                } else {
                    cima = w.getSystemWindowInsetTop();
                    baixo = w.getSystemWindowInsetBottom();
                }
                float d = getResources().getDisplayMetrics().density;
                margens = Math.round(cima / d) + "," + Math.round(baixo / d);
                if (pronta) web.evaluateJavascript("margens(" + margens + ")", null);
                return w;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        central.agendar(false);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.getBooleanExtra("apps", false) && pronta) web.evaluateJavascript("irPara('apps')", null);
    }

    @Override protected void onResume() {
        super.onResume();
        central.ouvir(new Runnable() {
            @Override public void run() {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        mostrar();
                    }
                });
            }
        });
        mostrar();
        conexao = new ConnectivityManager.NetworkCallback() {
            private boolean funcionando;

            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
                boolean agora = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                if (agora && !funcionando) central.conexaoVoltou();
                funcionando = agora;
            }

            @Override public void onLost(Network n) {
                funcionando = false;
            }
        };
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(conexao);
        // Volta da tela de permissão: continua a instalação que esperava por ela.
        String id = pendente();
        if (id != null) {
            prefs.edit().remove("pendente").apply();
            if (central.podeInstalar()) central.instalar(id);
        }
    }

    @Override protected void onPause() {
        central.ouvir(null);
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(conexao);
        super.onPause();
    }

    @Override protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        web.evaluateJavascript("voltar()", new ValueCallback<String>() {
            @Override public void onReceiveValue(String r) {
                if (!"true".equals(r)) finish();
            }
        });
    }

    /** O app que esperava a permissão. Fica salvo porque o Android pode fechar a central ao concedê-la. */
    private String pendente() {
        return System.currentTimeMillis() - prefs.getLong("pendenteEm", 0) < 10 * 60_000 ? prefs.getString("pendente", null) : null;
    }

    private void mostrar() {
        if (!pronta || isDestroyed()) return;
        try {
            web.evaluateJavascript("receber(" + central.estado() + ")", null);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private void abrirPermissao() {
        tentar(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
    }

    private void tentar(Intent i) {
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            // Aparelho sem essa tela ou sem navegador: não há o que abrir.
        }
    }

    /** O que a página pode pedir. As chamadas chegam em outra linha de execução. */
    private final class Ponte {
        @JavascriptInterface public void pronta() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    pronta = true;
                    web.evaluateJavascript("margens(" + margens + ")", null);
                    mostrar();
                    if (abrirApps) web.evaluateJavascript("irPara('apps')", null);
                    central.verificarAoAbrir();
                }
            });
        }

        @JavascriptInterface public void verificar() {
            central.verificar();
        }

        @JavascriptInterface public void instalar(final String id) {
            if (central.podeInstalar()) {
                central.instalar(id);
                return;
            }
            prefs.edit().putString("pendente", id).putLong("pendenteEm", System.currentTimeMillis()).commit();
            permissao();
        }

        @JavascriptInterface public void cancelar(String id) {
            central.cancelar(id);
        }

        @JavascriptInterface public void abrir(final String id) {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    Intent i = central.abertura(id);
                    if (i != null) tentar(i);
                }
            });
        }

        @JavascriptInterface public void configurar(String chave, boolean valor) {
            central.configurar(chave, valor);
        }

        @JavascriptInterface public void permissao() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    abrirPermissao();
                }
            });
        }

        /** Pede uma única vez para mostrar notificações (Android 13 em diante). */
        @JavascriptInterface public void pedirAvisos() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    if (Build.VERSION.SDK_INT < 33 || prefs.getBoolean("pediuAvisos", false)) return;
                    prefs.edit().putBoolean("pediuAvisos", true).apply();
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                }
            });
        }

        @JavascriptInterface public void credito() {
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    tentar(new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/in/edugarcya/")));
                }
            });
        }
    }
}
