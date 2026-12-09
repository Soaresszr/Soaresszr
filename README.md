# GOAT

Assistente pessoal no estilo Jarvis para Android. O assistente se chama **Soares**: um rosto de robô sobre um painel holográfico, com voz própria.

Criado e desenvolvido por **Renato Soares**.

**Baixar o app:** [GOAT (última versão)](../../releases/latest/download/GOAT.apk)

## O que ele faz
- **Voz:** ouve você pelo microfone e responde falando com uma voz neural própria (Piper "faber", pt-BR), que roda no celular sem internet.
- **Ativação por voz:** com ela ligada, é só dizer "Soares" e pedir.
- **Ouvir com o app fechado:** um serviço fica atento à palavra "Soares" (reconhecimento offline com Vosk, sem bipes) e traz o app para a frente, até com a tela bloqueada.
- **Inteligência:** responde qualquer pergunta com o Groq (chave grátis) ou o Claude (chave da Anthropic). Se um falhar, usa o outro.
- **Pesquisa na internet:** notícias, cotação, clima e afins.
- **Abre apps e sites:** "abre o YouTube", "toca Henrique e Juliano", "como chegar no shopping…".
- **Reconhecimento facial:** cadastre seu rosto na engrenagem; ao abrir, ele te reconhece e diz "Olá, chefe Renato. Estou à disposição." Tudo fica só no celular (face-api, offline).
- **Memória:** guarda o que você conta sobre você e lembra nas próximas conversas.
- **Lembretes e agenda:** notificações no horário e compromissos na agenda do Google.

## Primeiro uso
Na primeira abertura, a engrenagem abre sozinha: cole a sua chave do Groq ([console.groq.com/keys](https://console.groq.com/keys)) e, se quiser, a do Claude ([console.anthropic.com](https://console.anthropic.com)). As chaves ficam salvas só no seu celular, nunca neste repositório.

## Como o projeto está organizado
| Pasta / arquivo | O que é |
|---|---|
| `www/index.html` | A interface e o "cérebro" do Soaresszr (tudo em um arquivo). |
| `android/` | O app Android (Capacitor). |
| `android/app/src/main/java/.../PiperTtsPlugin.java` | A voz neural embutida. |
| `android/app/src/main/java/.../WakeService.java` | Escuta da palavra "Soares" com o app fechado. |
| `assets/` | Ícone e tela de abertura. |
| `.github/workflows/apk.yml` | Monta o APK sozinho a cada alteração. |

## Como atualizar
Edite os arquivos e envie para a branch `main`. O GitHub Actions monta um novo APK (uns 10–15 minutos) e publica em **Releases**.

## Atualizações
O app avisa quando sai versão nova: é só tocar em **Atualizar**. A assinatura fixa vem do segredo `GOAT_KEYSTORE` do repositório, então cada versão instala por cima sem apagar chaves, memória ou configurações.
