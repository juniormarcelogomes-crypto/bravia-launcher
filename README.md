# Bravia Launcher

Launcher leve em Kotlin para Android TV (foco em Sony Bravia, Android 9+ / `minSdk 28`), com navegação por controle remoto (D-pad).

## Recursos

- **Filmes e séries (TMDB):** abas *Descubra*, *Em Alta* e *Assistir Depois*, com trailer no YouTube e abertura em **Nuvio** ou **Stremio**.
- **Futebol:** agenda via JSON remoto (`guia-de-transmissoes/jogos.json`), widget do **Flamengo** em tempo real via API-Football e placares finais de outros jogos reaproveitando a mesma consulta diária (com gols e minutos sob demanda e cache local ao clicar no jogo).
- **Clima:** previsão local via Open-Meteo com cache offline.
- **Apps e sistema:** dock personalizável, *Todos os Apps* em gaveta lateral, *Apps Recentes*, limpeza de cache, atalho de *Entradas HDMI* (`TvInputManager`) e interceptação opcional do botão *Apps* via `AccessibilityService`.
- **Comando de voz:** roteamento via `SpeechRecognizer` (respeitando a escolha **TizenTube** ou **SmartTube**).

## Configuração de Build (GitHub Actions)

O workflow [.github/workflows/build.yml](.github/workflows/build.yml) gera o APK automaticamente em `push` para `main` ou via `workflow_dispatch`.

Configure os seguintes **Secrets** no repositório:

- `KEYSTORE_BASE64`: arquivo PKCS12 (`.p12`) codificado em Base64 (alias `bravia`)
- `KEYSTORE_PASSWORD`: senha da keystore
- `TMDB_API_KEY`: chave da API do TMDB
- `API_FOOTBALL_KEY`: chave da API-Football (`v3.football.api-sports.io`)
