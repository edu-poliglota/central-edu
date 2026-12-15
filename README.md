# Central Edu

Central de apps do Eduardo Garcia para Android: instala e atualiza o Syntaxa, o Declina e o LinguaCast, e a si mesma.

_Desenvolvido por Eduardo Garcia - 2026._

**Baixar:** https://github.com/edu-poliglota/central-edu/releases/latest/download/central-edu.apk (Android 8 ou mais novo)

## Como funciona

- O catálogo fica em `app/src/main/assets/catalogo.json`. A central lê esse arquivo direto do `main`; se não conseguir, usa a última cópia.
- A versão nova de cada app vem do último release do repositório público dele (`"fonte": "github"`) ou do `version.json` do site (`"fonte": "site"`).
- Antes de instalar, a central confere o pacote, a assinatura e, quando publicado, o SHA-256 do arquivo.
- Do Android 12 em diante, os apps que a própria central instalou são atualizados sem perguntar, com o celular parado.
- Sem bibliotecas: Java e uma página local (`app/src/main/assets`). A página nunca carrega nada da internet.

## Adicionar um app

Acrescente uma entrada ao `catalogo.json` e envie ao `main`. Não é preciso publicar outra versão da central.

| Campo | Conteúdo |
| --- | --- |
| `id` | letras minúsculas, números e hífen |
| `nome`, `descricao`, `cor` | o que aparece no cartão (cor `#RRGGBB`, escura, porque o texto é branco) |
| `icone` | PNG de 144 px em `data:image/png;base64,...` |
| `pacote` | o applicationId |
| `fonte`, `endereco` | `github` e `dono/repositório`, ou `site` e o endereço da pasta, terminado em `/` |
| `arquivo` | só para `github`: nome do APK no release, com `{versao}` se ele muda. Usado quando a API do GitHub recusa a consulta |
| `certificados` | SHA-256 do certificado: `apksigner verify --print-certs app.apk`, sem os dois-pontos |
| `certificadosAndroid8` | só para app que trocou de chave: a chave antiga |

## Publicar uma versão

Crie um release com a tag `vX.Y.Z` e escreva as notas. O GitHub gera o APK assinado e anexa ao release.

## Conferir no computador

- `./gradlew testDebugUnitTest assembleRelease`
- `python3 ferramentas/telas.py` percorre a interface e gera os prints em `build/telas`.
