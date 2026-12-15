"""Usa a central num emulador como uma pessoa usaria, com o LinguaCast de verdade:
instala (passando pela permissão), atualiza por cima e atualiza sozinha em segundo plano.
Uso: emulador.py central.apk. Os prints e o log ficam em build/emulador."""
import base64, pathlib, re, subprocess, sys, time, urllib.request
import xml.etree.ElementTree as ET

P, L, T = 'com.edupoliglota.central', 'app.linguacast.android', 'com.edupoliglota.central/.Tela'
ANTIGO = '1.2.0'
saida = pathlib.Path('build/emulador'); saida.mkdir(parents=True, exist_ok=True)

def adb(*a, falhar=True):
    r = subprocess.run(['adb', *a], capture_output=True, text=True, errors='replace')
    if falhar and r.returncode: raise SystemExit(f'adb {a}: {r.stdout}{r.stderr}')
    return (r.stdout + r.stderr).strip()
sh = lambda c, **k: adb('shell', c, **k)

def foto(n):
    png = subprocess.run(['adb', 'exec-out', 'screencap', '-p'], capture_output=True).stdout
    (saida / f'{n}.png').write_bytes(png)

def nos():
    sh('uiautomator dump /sdcard/t.xml', falhar=False)
    try: raiz = ET.fromstring(sh('cat /sdcard/t.xml', falhar=False))
    except ET.ParseError: return []
    return [(n.get('text') or n.get('content-desc') or '', n.get('resource-id') or '', [int(x) for x in re.findall(r'\d+', n.get('bounds'))]) for n in raiz.iter('node')]

def achar(*textos, prazo=40):
    """Espera um destes textos (ou ids) aparecer e devolve (qual, onde)."""
    fim = time.time() + prazo
    while time.time() < fim:
        vistos = nos()
        for t in textos:
            for texto, rid, b in vistos:
                if texto.lower() != t.lower() and rid != t: continue
                w, h = map(int, re.findall(r'(\d+)x(\d+)', sh('wm size'))[-1])
                coberto = t.endswith(' LinguaCast') and b[3] > h * .84  # a barra inferior fica por cima
                if b[2] - b[0] > 8 and b[3] - b[1] > 20 and not coberto: return t, b
                # Está na página, mas fora da parte visível: rola e procura de novo.
                sh(f'input swipe {w//2} {h*6//10} {w//2} {h*35//100} 400')
                break
        time.sleep(1)
    foto('falhou'); raise SystemExit(f'Não apareceu {textos}. Na tela: {[v[0] for v in nos() if v[0]]}')

def tocar(*textos, prazo=40):
    t, b = achar(*textos, prazo=prazo)
    sh(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); print('toquei:', t); return t

def versao():
    m = re.search(r'versionName=(\S+)', sh(f'dumpsys package {L}')); return m and m.group(1)

def esperar_versao(diferente_de, prazo=120):
    fim = time.time() + prazo
    while time.time() < fim:
        v = versao()
        if v and v != diferente_de: return v
        time.sleep(2)
    foto('falhou'); raise SystemExit(f'A versão não mudou (está {versao()}).')

def pedir(botao):
    if tocar(botao) and achar('Baixar agora', 'Cancelar LinguaCast', 'Cancelar', 'Install', 'Abrir LinguaCast', 'Conferindo', 'Instalando', prazo=20)[0] == 'Baixar agora':
        tocar('Baixar agora')

def abrir():
    sh(f'am force-stop {P}'); sh(f'am start -W -n {T} --ez apps true')

def verificar_tudo():
    time.sleep(20)  # o emulador recém-ligado ainda troca de tela sozinho
    adb('install', '-r', sys.argv[1]); sh(f'pm grant {P} android.permission.POST_NOTIFICATIONS', falhar=False)
    sh(f'am force-stop {P}'); sh(f'am start -W -n {T}'); achar('Ver meus apps'); foto('1-boas-vindas'); tocar('Ver meus apps')
    achar('Instalar LinguaCast', prazo=90); foto('2-apps')
    sh(f'pm clear {P}'); sh('svc wifi disable; svc data disable'); time.sleep(4); abrir(); tocar('Allow')
    achar('Não foi possível verificar agora. Confira a internet e tente de novo.'); foto('2b-sem-internet')
    sh('svc wifi enable; svc data enable'); achar('Instalar LinguaCast', prazo=90); print('OK verificou sozinha quando a internet voltou')

    # Sem permissão, a central abre a tela do Android e continua sozinha na volta.
    tocar('Instalar LinguaCast')
    if achar('Baixar agora', 'Allow from this source', prazo=20)[0] == 'Baixar agora': tocar('Baixar agora')
    achar('Allow from this source'); foto('3-permissao')
    tocar('Allow from this source'); time.sleep(2); sh('input keyevent BACK', falhar=False); time.sleep(2)
    frente = sh('dumpsys activity activities | grep -i resumedactivity', falhar=False)
    if P not in frente and 'packageinstaller' not in frente: sh(f'am start -n {T}')
    achar('Install', prazo=60); foto('4-confirmacao')
    # Quem sai da janela do Android consegue retomar pela central.
    sh(f'am start -n {T}'); tocar('Continuar LinguaCast'); achar('Install', prazo=60); print('OK retomou a confirmação'); tocar('Install')
    nova = esperar_versao(None); achar('Abrir LinguaCast'); foto('5-instalado'); print('OK instalou', nova)
    assert f'installer={P}' in sh(f'pm list packages -i {L}'), 'instalador não é a central'

    apk = saida / 'antigo.apk'
    urllib.request.urlretrieve(f'https://github.com/edu-poliglota/linguacast-android/releases/download/v{ANTIGO}/linguacast.apk', apk)
    def voltar_versao():
        adb('uninstall', L); adb('install', '-i', P, str(apk)); assert versao() == ANTIGO
    voltar_versao(); abrir(); achar('Atualizar LinguaCast'); foto('6-atualizacao'); pedir('Atualizar LinguaCast')
    print('OK atualizou sem confirmar:', esperar_versao(ANTIGO)); achar('Abrir LinguaCast')

    voltar_versao(); sh('input keyevent HOME'); time.sleep(5); print(sh(f'cmd jobscheduler run -f {P} 2'))
    print('OK atualizou em segundo plano:', esperar_versao(ANTIGO)); time.sleep(3)
    sh('cmd statusbar expand-notifications'); time.sleep(2); foto('7-aviso')
    assert any('LinguaCast foi atualizado' in n[0] for n in nos()), 'sem notificação'; print('OK avisou')

try:
    verificar_tudo()
finally:
    (saida / 'antigo.apk').unlink(missing_ok=True)
    log = adb('logcat', '-d', falhar=False); (saida / 'log.txt').write_text(log)
    ruins = [l for l in log.splitlines() if re.search(r'FATAL EXCEPTION|[IWE] Central |chromium.*(Uncaught|Refused)', l)]
    print('LOG:', *[l for l in ruins if '\tat ' not in l][-40:], sep='\n')
    eventos = adb('logcat', '-d', '-b', 'events', falhar=False).splitlines()
    print('TAREFAS:', adb('shell', f'dumpsys jobscheduler {P} | head -150', falhar=False))
    print('TELAS:', *[l[:260] for l in eventos if re.search(r'wm_(create|finish|destroy|pause|resume|stop|task_to_front|new_intent)|am_(kill|proc_died|crash|anr)', l) and re.search(P + r'|launcher|permission|packageinstaller', l)][-45:], sep='\n')
    # Os prints também saem no log do GitHub, pequenos, para quem só consegue ler o log.
    try:
        from PIL import Image
        import io
        for f in sorted(saida.glob('*.png')):
            i = Image.open(f).convert('RGB'); i.thumbnail((400, 900)); o = io.BytesIO(); i.save(o, 'JPEG', quality=55)
            print(f'PRINT {f.stem} {base64.b64encode(o.getvalue()).decode()}')
    except ImportError: pass
if P in adb('logcat', '-d', '-b', 'crash', falhar=False): sys.exit('A central fechou sozinha.')
