# world

Symulacja świata NPC. Grupa postaci startuje bez żadnej wiedzy i uczy się metodą prób i błędów. Z czasem postacie dzielą się wiedzą, budują osady i poprawiają własne zasady, a osady handlują i rywalizują ze sobą.

| Część | Technologie |
|---|---|
| Świat i widok | Java 25, JavaFX 25, Maven |
| Mózgi postaci | Python 3.14, uv |
| Połączenie | gRPC, Protocol Buffers |

**Status:** etapy 1 (mała osada), 2 (wspólna wiedza), 3 (tworzenie świata) i 4 (przepisywanie reguł) ukończone. Osada z jedną siecią uczoną PPO sama sadzi, magazynuje i buduje, przeżywa pięć zim i rośnie z 20 do 23 postaci; bez budowania wymiera w pierwszej zimie. W etapie 4 ta sama osada sama znalazła dwie reguły, które na niewidzianych ziarnach poprawiają jej wynik w 7 z 8 prób. Następny jest etap 5 (relacje między osadami).

## Dokumenty

- [ROADMAP.md](ROADMAP.md): etapy i kryteria ukończenia
- [docs/stage-1.md](docs/stage-1.md), [docs/stage-2.md](docs/stage-2.md), [docs/stage-3.md](docs/stage-3.md), [docs/stage-4.md](docs/stage-4.md): specyfikacje etapów, kroki i wyniki
- [docs/stage-5.md](docs/stage-5.md), [docs/stage-6.md](docs/stage-6.md): plany wstępne kolejnych etapów
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): technologie, kontrakt gRPC, decyzje
- [CLAUDE.md](CLAUDE.md): instrukcje dla Claude Code
