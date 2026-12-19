'use strict';
// A tela da central. Recebe o estado pronto do Android (receber) e devolve pedidos pela ponte (Nativo).
const $ = (id) => document.getElementById(id);
const tela = $('tela'), barra = $('barra'), folha = $('folha');
let estado = null, atual = 'boas', aberto = null, anterior = 'apps';

const esc = (t) => String(t).replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);
const icones = {
  engrenagem: '<circle cx="12" cy="12" r="3.2"/><circle cx="12" cy="12" r="7"/><path d="M12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1"/>',
  voltar: '<path d="M15 5l-7 7 7 7"/>',
  apps: '<rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5"/>',
  novidades: '<path d="M5 4h14v16H5zM9 9h6M9 13h6"/>',
};
const svg = (n) => `<svg viewBox="0 0 24 24" aria-hidden="true">${icones[n]}</svg>`;
const icone = (a, t) => a.icone ? `<img class="icone" src="${esc(a.icone)}" width="${t}" height="${t}" alt="">` : '';
const credito = '<button class="credito" data-faz="credito">Desenvolvido por Eduardo Garcia - 2026</button>';
const engrenagem = `<button class="redondo" data-faz="ajustes" aria-label="Configurações">${svg('engrenagem')}</button>`;
const voltarBotao = `<button class="voltar" data-faz="voltar" aria-label="Voltar">${svg('voltar')}</button>`;

function tamanho(b) {
  const mb = b / 1e6;
  return mb < 10 ? `${mb.toFixed(1).replace('.', ',')} MB` : `${Math.round(mb)} MB`;
}
function dia(iso) {
  const d = new Date(iso);
  return isNaN(d) ? '' : `${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')}`;
}
function quando(ms) {
  if (!ms) return 'Ainda não verificado.';
  const min = Math.floor((Date.now() - ms) / 60000);
  if (min < 1) return 'Verificado agora.';
  if (min < 60) return `Verificado há ${min} min.`;
  if (min < 1440) return `Verificado há ${Math.floor(min / 60)} h.`;
  const d = Math.floor(min / 1440);
  return `Verificado há ${d} ${d === 1 ? 'dia' : 'dias'}.`;
}
/** Notas em markdown simples: uma linha por item, sem os símbolos nem as linhas automáticas do GitHub. */
function notas(t) {
  const linhas = String(t || '').split(/\r?\n/).map((l) => l.replace(/^\s*(?:[-*•]|#+|\d+\.)\s+/, '').replace(/[*`]{1,3}/g, '').trim())
    .filter((l) => l && !/^(Merge pull request #|Full Changelog:|What's Changed$)/.test(l));
  return linhas.length ? `<ul class="notas">${linhas.map((l) => `<li>${esc(l)}</li>`).join('')}</ul>`
    : '<p class="texto">Esta versão saiu sem notas.</p>';
}

const acoes = { instalar: 'Instalar', atualizar: 'Atualizar', abrir: 'Abrir', indisponivel: 'Indisponível' };
const fases = { baixando: 'Baixando', conferindo: 'Conferindo', instalando: 'Instalando' };
const visiveis = () => estado.apps.filter((a) => !a.propria);
/** Precisa de um toque: versão nova ou instalação esperando confirmação. */
const pendente = (a) => a.acao === 'atualizar' || a.fase === 'confirmando';
/** Os pendentes primeiro; entre iguais, a ordem do catálogo. */
const emOrdem = () => visiveis().map((a, i) => [a, i]).sort((x, y) => pendente(y[0]) - pendente(x[0]) || x[1] - y[1]).map((x) => x[0]);
const app = (id) => estado.apps.find((a) => a.id === id);

function situacao(a) {
  if (a.acao === 'atualizar') return `<span aria-label="Da ${esc(a.instalada)} para a ${esc(a.nova)}">${esc(a.instalada)} → ${esc(a.nova)}</span>`;
  if (a.acao === 'abrir') return `<span>${esc(a.instalada)}${a.nova ? ', em dia' : ''}</span>`;
  if (a.acao === 'instalar') return `<span>${esc(a.nova)}${a.tamanho ? `, ${tamanho(a.tamanho)}` : ''}</span>`;
  return '<span>Sem informação da versão</span>';
}
function andamento(a) {
  return `<div class="progresso"><div><span>${fases[a.fase]}</span>${a.fase === 'baixando' ? `<span data-pct="${a.id}">${a.pct}%</span>` : ''}</div>
    <span class="trilho"><i data-trilho="${a.id}" style="width:${a.pct}%"></i></span></div>`;
}
function botao(a, classe) {
  if (a.fase === 'baixando') return `<button class="botao ${classe}" data-faz="cancelar" data-id="${a.id}">Cancelar</button>`;
  if (fases[a.fase]) return '';
  const rotulo = a.fase === 'confirmando' ? 'Continuar' : acoes[a.acao];
  return `<button class="botao ${classe}" data-faz="${a.acao === 'abrir' ? 'abrir' : 'instalar'}" data-id="${a.id}"
    aria-label="${rotulo} ${esc(a.nome)}"${a.acao === 'indisponivel' ? ' disabled' : ''}>${rotulo}</button>`;
}

function estadoDaVerificacao() {
  const n = visiveis().filter((a) => a.acao === 'atualizar').length;
  const resumo = n ? `${n} ${n === 1 ? 'atualização disponível' : 'atualizações disponíveis'}.` : quando(estado.verificadoEm);
  return `<div class="estado"><span class="texto" aria-live="polite">${estado.verificando ? 'Verificando…' : resumo}</span>
    <button data-faz="verificar"${estado.verificando ? ' disabled' : ''}>Verificar</button></div>
    ${estado.erro && !estado.verificando ? `<p class="aviso" role="alert">${esc(estado.erro)}</p>` : ''}`;
}

const telas = {
  boas() {
    const lugares = [['left:6%;top:24%;--g:-9deg', 112], ['right:5%;top:8%;--g:8deg', 100], ['left:37%;top:58%;--g:3deg', 112]];
    return `<div class="voo" aria-hidden="true">${visiveis().slice(0, 3).map((a, i) =>
      `<img class="icone" src="${esc(a.icone)}" width="${lugares[i][1]}" height="${lugares[i][1]}" style="${lugares[i][0]};animation-delay:-${i * 1.7}s" alt="">`).join('')}</div>
      <div class="boas"><h1>Central Edu</h1><p class="pt">Seus apps, sempre em dia.</p><p class="en" lang="en">Your apps, always up to date.</p></div>
      <div class="acoes"><button class="botao largo" data-faz="apps">Ver meus apps</button>
      <button class="botao largo suave" data-faz="buscar">Buscar atualizações</button></div>${credito}`;
  },
  apps() {
    return `<div class="topo"><h1>Meus apps</h1>${engrenagem}</div>${estadoDaVerificacao()}
      <div class="lista">${emOrdem().map((a) => `<section class="app${pendente(a) ? ' pendente' : ''}" style="background:${esc(a.cor)}">
        ${pendente(a) ? `<span class="selo">${a.fase === 'confirmando' ? 'Falta confirmar' : 'Atualização disponível'}</span>` : ''}
        <button class="quem" data-faz="detalhes" data-id="${a.id}" aria-label="Detalhes de ${esc(a.nome)}">${icone(a, 56)}<span><strong>${esc(a.nome)}</strong><span>${esc(a.descricao)}</span></span></button>
        ${a.erro ? `<p class="erro" role="alert">${esc(a.erro)}</p>` : ''}
        <div class="pe">${fases[a.fase] ? andamento(a) : a.fase === 'confirmando' ? '<span>Esperando sua confirmação</span>' : situacao(a)}${botao(a, '')}</div></section>`).join('')}</div>${credito}`;
  },
  detalhes() {
    const a = app(aberto);
    return `<div class="topo">${voltarBotao}</div>
      <div class="cabeca">${icone(a, 84)}<div><h1>${esc(a.nome)}</h1><p class="texto">${esc(a.descricao)}</p></div></div>
      ${a.nova ? `<div class="cartao fatos"><div><b>${esc(a.nova)}</b><span class="texto">Versão</span></div>
        <div><b>${a.tamanho ? tamanho(a.tamanho) : '–'}</b><span class="texto">Tamanho</span></div>
        <div><b>${dia(a.data) || '–'}</b><span class="texto">Publicado</span></div></div>` : ''}
      ${a.erro ? `<p class="falha" role="alert">${esc(a.erro)}</p>` : ''}
      ${fases[a.fase] ? `<div class="baixando">${andamento(a)}</div>` : ''}
      ${a.fase === 'confirmando' ? '<div class="baixando">O Android está esperando sua confirmação.</div>' : ''}
      ${a.acao === 'atualizar' && !a.fase ? `<p class="texto" style="margin-bottom:14px">Instalada: ${esc(a.instalada)}</p>` : ''}
      ${botao(a, `largo${a.fase === 'baixando' ? ' claro' : a.acao === 'abrir' ? ' suave' : ''}`)}
      ${a.nova ? `<section class="cartao bloco" style="margin-top:14px"><h2>Novidades da ${esc(a.nova)}</h2>${notas(a.notas)}</section>` : ''}${credito}`;
  },
  novidades() {
    const com = visiveis().filter((a) => a.nova).sort((x, y) => (y.data || '').localeCompare(x.data || ''));
    return `<div class="topo"><h1>Novidades</h1>${engrenagem}</div>${com.map((a) => `<section class="cartao bloco">
      <div class="novidade">${icone(a, 44)}<div><h2>${esc(a.nome)} ${esc(a.nova)}</h2><p class="texto">${dia(a.data) ? `Publicado em ${dia(a.data)}` : ''}</p></div></div>${notas(a.notas)}</section>`).join('')
      || '<p class="texto">As novidades aparecem aqui depois da primeira verificação.</p>'}${credito}`;
  },
  ajustes() {
    const propria = estado.apps.find((a) => a.propria);
    const chave = (c, t, d) => `<button class="ajuste" role="switch" aria-checked="${estado[c]}" data-faz="chave" data-id="${c}"><span><b>${t}</b><span class="texto">${d}</span></span><span class="chave"></span></button>`;
    const central = propria && (propria.acao === 'atualizar' || propria.fase);
    return `<div class="topo">${voltarBotao}<h1>Configurações</h1></div>
      <p class="rotulo">Atualizações</p><div class="cartao">
      ${chave('avisar', 'Avisar versão nova', 'Notificação mesmo com a central fechada')}
      ${estado.silencioso ? chave('sozinho', 'Atualizar sozinho', 'Com o celular parado, para os apps que a central instalou') : ''}
      ${chave('wifi', 'Baixar só no Wi-Fi', 'Nos dados móveis, pergunta antes')}</div>
      <p class="rotulo">Permissão</p><div class="cartao"><div class="ajuste"><span><b>Instalar apps</b><span class="texto">${estado.permissao ? 'Autorizada no Android' : 'Falta autorizar no Android'}</span></span>
      <button class="botao ${estado.permissao ? 'claro' : ''}" data-faz="permissao">${estado.permissao ? 'Ver' : 'Autorizar'}</button></div></div>
      <p class="rotulo">Esta central</p><div class="cartao"><div class="ajuste"><span><b>Central Edu ${esc(estado.versao)}</b>
      <span class="texto" aria-live="polite">${propria && propria.erro ? esc(propria.erro) : central ? (fases[propria.fase] ? `${fases[propria.fase]} a ${esc(propria.nova)}` : `Versão ${esc(propria.nova)} disponível`)
        : estado.verificando ? 'Verificando…' : estado.erro ? 'Não foi possível verificar' : propria && propria.nova ? 'Em dia' : quando(estado.verificadoEm)}</span></span>
      ${central ? botao(propria, '') : `<button class="botao suave" data-faz="verificar"${estado.verificando ? ' disabled' : ''}>Verificar</button>`}</div></div>${credito}`;
  },
};

function desenhar(inicio) {
  if (!estado) return;
  if (atual === 'detalhes' && !app(aberto)) atual = 'apps';
  // Redesenhar apagaria o foco de quem usa leitor de tela.
  const f = document.activeElement, foco = f && f.dataset && f.dataset.faz ? [f.dataset.faz, f.dataset.id || ''] : null;
  const rolagem = tela.scrollTop, comBarra = atual === 'apps' || atual === 'novidades';
  tela.className = comBarra ? '' : 'sem-barra';
  tela.innerHTML = telas[atual]();
  tela.scrollTop = inicio ? 0 : rolagem;
  barra.hidden = !comBarra;
  const pendentes = visiveis().filter(pendente).length;
  barra.innerHTML = [['apps', 'Apps'], ['novidades', 'Novidades']].map(([t, n]) =>
    `<button data-faz="${t}"${atual === t ? ' aria-current="page"' : ''}><span class="aba">${svg(t)}${t === 'apps' && pendentes ? `<i class="conta">${pendentes}</i>` : ''}</span>${n}${t === 'apps' && pendentes ? `<span class="so-leitor">, ${pendentes} ${pendentes === 1 ? 'atualização' : 'atualizações'}</span>` : ''}</button>`).join('');
  if (foco && !inicio) {
    const b = [...document.querySelectorAll('[data-faz]')].find((e) => e.dataset.faz === foco[0] && (e.dataset.id || '') === foco[1]);
    if (b) b.focus({ preventScroll: true });
  }
}

function irPara(t) {
  if (t === 'ajustes' || t === 'detalhes') anterior = atual === 'novidades' ? 'novidades' : 'apps';
  if (t === 'apps' && atual !== 'apps') Nativo.pedirAvisos();
  atual = t;
  desenhar(true);
}

/** Usada também pelo botão Voltar do Android: true se havia para onde voltar dentro da central. */
function voltar() {
  if (!folha.hidden) { folha.hidden = true; return true; }
  if (atual === 'ajustes' || atual === 'detalhes') { irPara(anterior); return true; }
  if (atual === 'novidades') { irPara('apps'); return true; }
  return false;
}

function perguntarDados(a) {
  folha.innerHTML = `<div role="dialog" aria-modal="true" aria-labelledby="pergunta"><h2 id="pergunta">Baixar nos dados móveis?</h2>
    <p class="texto" style="margin-top:8px">O ${esc(a.nome)} ${esc(a.nova)} tem ${tamanho(a.tamanho)}.</p>
    <div class="acoes"><button class="botao largo" data-faz="confirmar" data-id="${a.id}">Baixar agora</button>
    <button class="botao largo suave" data-faz="fechar">Esperar o Wi-Fi</button></div></div>`;
  folha.hidden = false;
  folha.querySelector('button').focus();
}

const pedidos = {
  apps: () => irPara('apps'),
  novidades: () => irPara('novidades'),
  ajustes: () => irPara('ajustes'),
  buscar: () => { Nativo.verificar(); irPara('apps'); },
  detalhes: (id) => { aberto = id; irPara('detalhes'); },
  voltar: () => voltar(),
  verificar: () => Nativo.verificar(),
  credito: () => Nativo.credito(),
  permissao: () => Nativo.permissao(),
  chave: (c) => Nativo.configurar(c, !estado[c]),
  abrir: (id) => Nativo.abrir(id),
  cancelar: (id) => Nativo.cancelar(id),
  fechar: () => { folha.hidden = true; },
  confirmar: (id) => { folha.hidden = true; Nativo.instalar(id); },
  instalar: (id) => {
    const a = app(id);
    if (estado.wifi && estado.dadosMoveis && a.fase !== 'confirmando') perguntarDados(a);
    else Nativo.instalar(id);
  },
};
document.addEventListener('click', (e) => {
  if (e.target === folha) { folha.hidden = true; return; }
  const b = e.target.closest('[data-faz]');
  if (b && !b.disabled) pedidos[b.dataset.faz](b.dataset.id);
});

const semPct = (e) => JSON.stringify(e, (k, v) => k === 'pct' ? 0 : v);
function receber(novo) {
  const primeira = !estado, igual = semPct(novo) === semPct(estado);
  estado = novo;
  // Só a porcentagem andou: muda no lugar. Redesenhar a cada 1% faria o toque em Cancelar se perder.
  if (igual) {
    for (const a of novo.apps) {
      document.querySelectorAll(`[data-pct="${a.id}"]`).forEach((e) => { e.textContent = `${a.pct}%`; });
      document.querySelectorAll(`[data-trilho="${a.id}"]`).forEach((e) => { e.style.width = `${a.pct}%`; });
    }
    return;
  }
  // As boas-vindas só são redesenhadas se preciso, para não reiniciar a animação.
  if (primeira || atual !== 'boas') desenhar(primeira);
}
function margens(cima, baixo) {
  document.documentElement.style.setProperty('--cima', `${cima}px`);
  document.documentElement.style.setProperty('--baixo', `${baixo}px`);
}
Nativo.pronta();
