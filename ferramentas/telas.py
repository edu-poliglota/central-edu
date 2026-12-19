"""Abre a interface no Chromium com um Android de mentira, percorre os fluxos e gera os prints em build/telas."""
import json, pathlib, sys
from playwright.sync_api import sync_playwright
raiz = pathlib.Path(__file__).resolve().parent.parent
cat = json.loads((raiz / 'app/src/main/assets/catalogo.json').read_text())['apps']
saida = raiz / 'build/telas'; saida.mkdir(parents=True, exist_ok=True)
extra = {
 'syntaxa': dict(instalada='2.5.5', nova='2.5.7', acao='atualizar', tamanho=107378201, data='2026-12-12T21:17:03Z', notas=''),
 'declina': dict(instalada='1.7.0', nova='1.7.0', acao='abrir', tamanho=6200066, data='2026-12-14T00:49:12Z',
   notas='- Aprender: os 6 casos em blocos, na ordem de estudo.\r\n- Treinar por caso, com "Ver a regra" no feedback.\r\n- Teclado fonético para estudantes (como QWERTY).\r\n- Leituras: toque em qualquer palavra para ouvir e ver o significado; botão Recomeçar.'),
 'slovo': dict(instalada='', nova='1.0.1', acao='instalar', tamanho=101096149, data='2026-12-16T12:00:00Z',
   notas='- Entrar com Google: as listas do site aparecem no app.'),
 'linguacast': dict(instalada='', nova='1.3.0', acao='instalar', tamanho=1497566, data='2026-12-11T16:20:00Z',
   notas='Merge pull request #56 from x/y\n\nInclui o Podcast Republic em Apps que contam e exibe Configurações ao lado da engrenagem.'),
}
apps = [dict({k: a[k] for k in ('id','nome','descricao','cor','icone')}, propria=False, fase='', pct=0, erro='', **extra[a['id']]) for a in cat if a['id'] in extra]
apps.append(dict(id='central', nome='Central Edu', descricao='', cor='#2B44D6', icone='', propria=True, instalada='1.0.0', nova='1.0.0', acao='abrir', fase='', pct=0, erro='', tamanho=95000, data='', notas=''))
falso = '''window.feitos=[]; window.E=%s;
window.Nativo=new Proxy({}, {get:(_,n)=>(...a)=>{ feitos.push([n,...a]); if(n==='pronta') setTimeout(()=>{margens(36,20); receber(JSON.parse(JSON.stringify(E)));}); if(n==='configurar'){E[a[0]]=a[1]; manda();} }});
window.manda=()=>receber(JSON.parse(JSON.stringify(E))); window.A=(id)=>E.apps.find(a=>a.id===id);''' % json.dumps(dict(
  apps=apps, verificando=False, erro='', versao='1.0.0', permissao=True, silencioso=True, dadosMoveis=False, avisar=True, sozinho=True, wifi=True, verificadoEm=0))
erros = []
def certo(c, m):
    print('ok  ' if c else 'FALHA', m); c or erros.append(m)
with sync_playwright() as p:
    b = p.chromium.launch(executable_path=sys.argv[1] if len(sys.argv) > 1 else None)
    def nova(w=390, h=844):
        g = b.new_page(viewport=dict(width=w, height=h), device_scale_factor=2, has_touch=True)
        g.on('pageerror', lambda e: erros.append(str(e))); g.on('console', lambda m: m.type == 'error' and erros.append(m.text))
        g.add_init_script(falso); g.goto((raiz / 'app/src/main/assets/index.html').as_uri()); g.wait_for_timeout(250)
        g.evaluate('E.verificadoEm=Date.now(); manda()'); return g
    def foto(g, n):
        g.screenshot(path=str(saida / f'{n}.png'))
        certo(g.evaluate('document.documentElement.scrollWidth<=innerWidth && tela.scrollWidth<=tela.clientWidth'), f'{n}: nada vaza para o lado')
    toque = lambda g, f, i=None: g.tap(f'[data-faz="{f}"]' + (f'[data-id="{i}"]' if i else ''))
    ult = lambda g: g.evaluate('feitos[feitos.length-1]')
    g = nova(); foto(g, '1-boas-vindas'); toque(g, 'apps'); foto(g, '2-apps')
    certo(g.evaluate("[...document.querySelectorAll('.app')].map(e=>e.classList.contains('pendente'))") == [True] + [False] * (len(apps) - 2), 'só o app com atualização fica destacado')
    g.evaluate("Object.assign(A('linguacast'),{acao:'atualizar',instalada:'1.2.0'}); manda()")
    certo(g.evaluate("[...document.querySelectorAll('.app strong')].map(e=>e.textContent)")[:2] == ['Syntaxa', 'LinguaCast'], 'pendentes sobem para o topo')
    certo(g.inner_text('.conta') == '2', 'aba Apps mostra 2 pendentes'); foto(g, '2c-destaque')
    g.evaluate("Object.assign(A('linguacast'),{acao:'instalar',instalada:''}); manda()")
    toque(g, 'instalar', 'syntaxa'); certo(ult(g) == ['instalar', 'syntaxa'], 'Atualizar chama o instalador')
    g.evaluate("Object.assign(A('syntaxa'),{fase:'baixando',pct:1}); manda()")
    g.evaluate("window.antes=document.querySelector('[data-faz=cancelar]'); A('syntaxa').pct=64; manda()")
    certo(g.evaluate("antes.isConnected && document.querySelector('[data-pct=syntaxa]').textContent==='64%'"), 'porcentagem anda sem recriar o botão Cancelar')
    foto(g, '3-baixando'); toque(g, 'cancelar', 'syntaxa'); certo(ult(g) == ['cancelar', 'syntaxa'], 'Cancelar funciona')
    g.evaluate("Object.assign(A('syntaxa'),{fase:'confirmando',pct:100}); manda()")
    certo(g.inner_text('[data-faz=instalar][data-id=syntaxa]') == 'Continuar', 'quem fechou a janela do Android pode continuar')
    g.evaluate("Object.assign(A('syntaxa'),{fase:'',erro:'O download falhou. Confira a internet e tente de novo.'}); E.erro='Não foi possível verificar: Declina.'; manda()"); foto(g, '4-erros')
    g.evaluate("Object.assign(A('syntaxa'),{erro:'',acao:'abrir',instalada:'2.5.7'}); E.erro=''; manda()")
    toque(g, 'abrir', 'syntaxa'); certo(ult(g) == ['abrir', 'syntaxa'], 'Abrir funciona depois de atualizar')
    g.evaluate('E.dadosMoveis=true; manda()'); n = g.evaluate('feitos.length'); toque(g, 'instalar', 'linguacast')
    certo(g.evaluate('feitos.length') == n, 'nos dados móveis pergunta antes'); foto(g, '5-dados-moveis')
    certo(g.evaluate('voltar()') and g.evaluate('folha.hidden'), 'Voltar fecha a pergunta')
    toque(g, 'instalar', 'linguacast'); toque(g, 'confirmar'); certo(ult(g) == ['instalar', 'linguacast'], 'Baixar agora instala')
    toque(g, 'detalhes', 'linguacast'); foto(g, '6-detalhes'); certo('Merge' not in g.inner_text('.notas'), 'esconde a linha automática do GitHub'); certo(g.evaluate('voltar() && atual') == 'apps', 'Voltar sai dos detalhes')
    toque(g, 'novidades'); foto(g, '7-novidades'); toque(g, 'ajustes'); foto(g, '8-configuracoes')
    toque(g, 'chave', 'sozinho'); certo(ult(g) == ['configurar', 'sozinho', False], 'chave desliga')
    certo(g.get_attribute('[data-id=sozinho]', 'aria-checked') == 'false', 'chave mostra desligada')
    g.evaluate("Object.assign(A('central'),{acao:'atualizar',nova:'1.1.0'}); manda()"); toque(g, 'instalar', 'central')
    toque(g, 'confirmar'); certo(ult(g) == ['instalar', 'central'], 'a central se atualiza')
    g.evaluate('voltar(); voltar()'); certo(g.evaluate('voltar()') is False, 'Voltar na lista fecha a central')
    g.evaluate("A('syntaxa').nome='<img src=x onerror=alert(1)>'; manda()"); certo(g.evaluate("!document.querySelector('img[src=x]')"), 'texto do catálogo não vira código')
    p2 = nova(320, 568); foto(p2, 'p-boas-vindas'); certo(p2.evaluate("Math.max(...[...document.querySelectorAll('.voo img')].map(e=>e.getBoundingClientRect().bottom)) <= document.querySelector('h1').getBoundingClientRect().top"), 'ícones não cobrem o título'); toque(p2, 'apps'); foto(p2, 'p-apps'); toque(p2, 'ajustes'); foto(p2, 'p-configuracoes')
print('ERROS:', erros) if erros else print('tudo certo'); sys.exit(bool(erros))
