# CLAUDE.md

Symulacja świata NPC: postacie startują bez żadnej wiedzy, uczą się metodą prób i błędów i z czasem tworzą własny świat. Projekt rośnie etapami.

## Dokumenty

Przeczytaj je przed pierwszą zmianą w sesji:

- `ROADMAP.md`: wszystkie etapy, status i kryteria ukończenia.
- `docs/stage-1.md`, `docs/stage-2.md`, `docs/stage-3.md`, `docs/stage-4.md`: specyfikacje ukończonych etapów, parametry, kroki i wyniki odbioru.
- `docs/stage-5.md`: plan wstępny bieżącego etapu, do doprecyzowania przed pierwszym krokiem. `docs/stage-6.md`: plan wstępny kolejnego.
- `docs/ARCHITECTURE.md`: technologie, kontrakt gRPC i decyzje z uzasadnieniem.

## Jak pracujemy

- Bieżący krok to pierwszy nieodhaczony krok w specyfikacji bieżącego etapu (etapy 1–4 są ukończone, bieżący to etap 5). Rób jeden krok naraz i kończ go dopiero, gdy spełnia warunek „Gotowe, gdy”.
- Nie dokładaj niczego z późniejszych etapów (model językowy, Unity), dopóki `ROADMAP.md` ich nie odblokuje.
- Gdy specyfikacja czegoś nie rozstrzyga, zajrzyj do sekcji „Do decyzji” w specyfikacji etapu. Przyjmij wartość domyślną i opisz wybór w podsumowaniu kroku.
- Po każdym kroku uruchom testy obu części i odhacz krok. Nową decyzję albo zmianę kontraktu dopisz do `docs/ARCHITECTURE.md`.

## Zasady architektury

1. Świat (Java) jest sędzią: trzyma zasady, czas i zasoby oraz liczy nagrody. Mózgi (Python) dostają tylko to, co postać widzi, i odsyłają ruchy.
2. `world-core` nie zależy od JavaFX ani gRPC i działa bez okna. Start bez okna mieszka w `world-app`, okno w `world-view`.
3. Zegar należy do świata: jedna tura to jedno wywołanie `Brain.Step` za całą grupę.
4. Kontrakt między procesami żyje tylko w `proto/brain.proto`. Kod z proto generuje build albo skrypt; nie edytuj go ręcznie.
5. Każde losowanie w Javie i Pythonie bierze ziarno z konfiguracji. Ten sam seed daje ten sam przebieg co do tury.
6. Parametry świata i uczenia trzymaj w konfiguracji, nie w kodzie.
7. Widok tylko czyta stan świata. Nie zmienia go i nie liczy niczego, co wpływa na symulację.

## Konwencje

- Java 25, Maven z modułami, pakiety `com.pgoogol.npcworld.*`. Globalne reguły z `~/.claude/` obowiązują dalej; ten plik dodaje reguły projektu.
- Python 3.14, zależności przez uv w `brain/pyproject.toml`.
- Testy: JUnit 5 i AssertJ w Javie, pytest w Pythonie. Każda zasada świata ma własny test.
- Kod, identyfikatory i komentarze w kodzie po angielsku, dokumentacja po polsku.

## Komendy

Sprawdzone w kroku 1.1 w PowerShellu. Java wymaga JDK 25 w `JAVA_HOME`; Mavena i Pythona 3.14 pobierają wrapper i uv.

Build i testy Javy (generuje też klasy z proto), w katalogu `world/`:

```
.\mvnw.cmd verify
```

Testy jednego modułu, np. `world-core`, razem z modułami, od których zależy:

```
.\mvnw.cmd -pl world-core -am verify
```

Python, w katalogu `brain/`. Kod z proto generuj po każdej zmianie `proto/brain.proto` i po świeżym klonie:

```
uv sync
uv run python scripts/gen_proto.py
uv run pytest
```

Start serwera mózgów, w katalogu `brain/` (`--kind random` daje mózg losowy; Ctrl+C zatrzymuje):

```
uv run python -m brain.server
```

Świat bez okna przeciwko działającemu serwerowi, w katalogu głównym repo, po `.\mvnw.cmd verify`. `java` w PATH może wskazywać starsze JDK, dlatego przez `JAVA_HOME`:

```
& "$env:JAVA_HOME\bin\java" -jar world\world-app\target\world-app.jar --ticks 1000
```

Tryb treningu, w katalogu `brain/`. Skrypt sam startuje serwer mózgów, puszcza świat bez okna i zapisuje tablice. Statystyki lądują w `out/<wariant>.csv`, tablice w `brain/data/`. Każdy przebieg zaczyna od pustych tablic, chyba że dostanie `--resume`:

```
uv run python scripts/train.py --variant self
uv run python scripts/train.py --variant fixed
uv run python scripts/train.py --variant random
```

Pomiar wytrenowanych tablic bez uczenia (`out/<wariant>-eval.csv`) i porównanie wariantów:

```
uv run python scripts/train.py --variant self --evaluate --ticks 50000
uv run python scripts/summarize.py
```

Etap 2 (osada z pokoleniami), w katalogu `brain/`. `--sharing` wybiera mechanizmy wymiany wiedzy (`all`, `none`, `inherit`, `observe`, `map`), `--name` nazywa pliki wyjściowe i katalog tablic, `--episodes` zapisuje dziennik epizodów:

```
uv run python scripts/train.py --variant random --config ../config/stage-2.yaml --name s2-random --ticks 100000
uv run python scripts/train.py --variant self --config ../config/stage-2.yaml --name s2-all --sharing all --episodes
uv run python scripts/train.py --variant self --config ../config/stage-2.yaml --name s2-none --sharing none --episodes
uv run python scripts/generations.py --baseline s2-random --runs s2-all s2-none
```

Etap 3, osada ze scenariusza, w katalogu `brain/`. `--settlement` zapisuje `out/<nazwa>-settlement.csv`, a `winters.py` liczy z niego przeżycie zim:

```
uv run python scripts/train.py --variant scripted --config ../config/stage-3.yaml --name s3-scripted --settlement
uv run python scripts/train.py --variant scripted-nobuild --config ../config/stage-3.yaml --name s3-scripted-nobuild --settlement
uv run python scripts/winters.py --runs s3-scripted s3-scripted-nobuild
```

Sieć PPO (kroki 3.9–3.11) wymaga grupy `nn`, czyli PyTorcha, także w testach: `uv run --group nn pytest`. Bez niej testy sieci są pomijane. Sieć na świecie etapu 2 i pomiar pokoleń, w katalogu `brain/`:

```
uv run --group nn python scripts/train.py --variant network --config ../config/stage-2.yaml --name s2-network --episodes
uv run python scripts/generations.py --baseline s2-random --runs s2-all s2-network
```

Scenariusz z samych umiejętności (krok 3.10), z budowaniem i bez:

```
uv run python scripts/train.py --variant skills-scripted --config ../config/stage-3.yaml --name s3-skills-scripted --settlement
uv run python scripts/train.py --variant skills-scripted-nobuild --config ../config/stage-3.yaml --name s3-skills-scripted-nobuild --settlement
```

Uczenie sieci na świecie etapu 3 w epizodach (krok 3.11). `--episode-ticks` startuje nowy świat, gdy osada wymrze albo epizod się skończy, i zapisuje `out/<nazwa>-curve.csv`. `--set` uruchamia przebieg na zmienionej kopii konfiguracji (krótsze pory roku, inny port, żeby puścić kilka przebiegów naraz). `--resume` z `--data-dir` kontynuuje zapisaną sieć:

```
uv run --group nn python scripts/train.py --variant network --config ../config/stage-3.yaml --name s3-network --ticks 600000 --episode-ticks 4000 --set seasons.season_ticks=250
uv run --group nn python scripts/train.py --variant network-nobuild --config ../config/stage-3.yaml --name s3-network-nobuild --ticks 600000 --episode-ticks 4000 --set seasons.season_ticks=250 --set brain.address=localhost:50061
uv run python scripts/curve.py --runs s3-network s3-network-nobuild
```

Program nauczania z rozbiegiem (krok 3.11): do tury W osadą kieruje scenariusz z kroku 3.10, potem sieć; W maleje z etapu na etap. Każdy etap to jeden przebieg `train.py` z `--resume`, a krzywe lądują w `out/<nazwa>-w<W>-curve.csv`. Program startuje od sieci, która już umie przeżyć (`--resume` bierze `brain/data/<nazwa>/network.pt`):

```
uv run --group nn python scripts/curriculum.py --name s3-l --resume --warmups 1400 1000 500 250 0 --ticks 600000 --set brain.network.entropy=0.01 --set brain.network.skill_ticks=16
```

Z `--set brain.network.checkpoint_every_episodes=25` program zapisuje kopie sieci po drodze. Każdą mierzy na pięciu latach i najlepszą kopiuje do `brain/data/<nazwa>-best/`:

```
uv run --group nn python scripts/best.py --name s3-r --set brain.network.skill_ticks=16
```

Odebrana sieć etapu 3 leży w repozytorium jako `brain/models/stage-3-network.pt`. Pomiar na pięciu latach wymaga jej w katalogu danych, bo serwer szuka `network.pt`:

```
New-Item -ItemType Directory -Force data\s3-z2-best; Copy-Item models\stage-3-network.pt data\s3-z2-best\network.pt
uv run --group nn python scripts/train.py --variant network --config ../config/stage-3.yaml --name s3-z2-best --data-dir data/s3-z2-best --evaluate --settlement
uv run python scripts/winters.py --runs s3-z2-best-eval
```

Pomiar mózgu na wielu planszach (każdy seed to inna plansza i inni założyciele), pięć lat bez uczenia. Wynik: przeżyte zimy, postacie po pięciu latach i czy spełnione jest kryterium etapu 3:

```
uv run python scripts/seeds.py --variant skills-scripted --name script --seeds 42 1 2 3 4 5 6 7 8 9 10
uv run --group nn python scripts/seeds.py --variant network --data-dir data/s3-z2-best --name net
```

Pomiar dowolnej wytrenowanej sieci na pięciu latach, bez uczenia:

```
uv run --group nn python scripts/train.py --variant network --config ../config/stage-3.yaml --name s3-network --evaluate --settlement
uv run python scripts/winters.py --runs s3-network-eval
```

Etap 4, sędzia reguł, w katalogu `brain/`. Skrypt sam startuje serwer mózgów (domyślnie scenariusz z umiejętności, zamrożony), puszcza świat do tury `--at` na obecnych regułach i porównuje kandydata na parach prób. Pliki reguł (JSON albo YAML) są w `config/rules/`:

```
uv run python scripts/judge.py --candidate ../config/rules/winter-ration-zero.json
uv run python scripts/judge.py --candidate nowe.json --current obecne.json --at 1000 --seeds 1,2,3,4,5,6,7,8
```

Etap 4, ewolucja reguł, w katalogu `brain/`. Wymaga bazy z Docker Compose, a `--proposer model` także serwera LM Studio na porcie 1234 (sekcja `rules_model` w konfiguracji). Sieć musi leżeć w `brain/data/s3-z2-best/` (zob. pomiar odebranej sieci etapu 3):

```
uv run --group nn python scripts/evolve.py --variant network --data-dir data/s3-z2-best --rounds 15
uv run --group nn python scripts/evolve.py --variant network --data-dir data/s3-z2-best --rounds 15 --proposer model
uv run --group nn python scripts/judge.py --variant network --data-dir data/s3-z2-best --candidate ../config/rules/evolved-network.json
```

Przebieg ewolucji w oknie z panelem reguł. Mózg i adres muszą być te same co w przebiegu:

```
uv run --group nn python scripts/watch.py --run 8 --variant network --data-dir data/s3-z2-best --tps 100 --set brain.address=localhost:50328
```

Windows potrafi zarezerwować zakresy portów (`netsh int ipv4 show excludedportrange protocol=tcp`). Gdy serwer mózgów nie może się podpiąć do 50051, dodaj do `train.py` i skryptów `--set brain.address=localhost:<wolny port>` (na przykład 50301), a do `brain.server` przekaż konfigurację z tym samym adresem.

Pomiar tempa etapu 3, w katalogu `brain/` (wiersz z siecią wymaga grupy `nn`):

```
uv run --group nn python scripts/speed.py --ticks 4000 --npcs 20 50
```

Kronika etapu 3 w PostgreSQL. Baza z Docker Compose w katalogu głównym repo (port 55432); serwer mózgów musi działać dla `run` i `resume`:

```
docker compose up -d
```

```
& "$env:JAVA_HOME\bin\java" -jar world\world-history\target\world-history.jar run --config config/stage-3.yaml --ticks 2500 --save-every 1000
```

```
& "$env:JAVA_HOME\bin\java" -jar world\world-history\target\world-history.jar resume --save 2 --ticks 500
```

Pytania do kroniki: `runs`, `npc --run 1 --npc 20`, `year --run 1 --year 0` (lata liczone od zera). Testy `world-history` potrzebują Dockera; bez niego są pomijane.

Okno na zapisanym świecie (serwer mózgów musi działać; okno niczego w kronice nie zmienia):

```
& "$env:JAVA_HOME\bin\java" -jar world\world-history\target\world-history.jar show --save 2 --tps 50
```

Tryb pokazu etapu 3: serwer w katalogu `brain/` (scenariusz z umiejętności albo `--kind network --data-dir data/<nazwa>` dla wytrenowanej sieci), okno w katalogu głównym repo:

```
uv run python -m brain.server --config ../config/stage-3.yaml --kind skills-scripted --mode show
uv run --group nn python -m brain.server --config ../config/stage-3.yaml --kind network --mode show --data-dir data/s3-z2-best
```

```
& "$env:JAVA_HOME\bin\java" -jar world\world-view\target\world-view.jar --config config\stage-3.yaml --tps 100
```

Tryb pokazu etapu 2: serwer w katalogu `brain/`, okno w katalogu głównym repo. W `config/stage-2.yaml` nikt się nie starzeje przez pierwsze 150 000 tur, więc narodziny zobaczysz dopiero po rozruchu albo z `--tps 400`:

```
uv run python -m brain.server --config ../config/stage-2.yaml --mode show --data-dir data/s2-all
```

```
& "$env:JAVA_HOME\bin\java" -jar world\world-view\target\world-view.jar --config config\stage-2.yaml
```

Tryb pokazu etapu 1: najpierw serwer z wytrenowanymi tablicami w katalogu `brain/`, potem okno w katalogu głównym repo. `--tps 50` przyspiesza pokaz, `--snapshot out\show.png` zapisuje zrzut okna:

```
uv run python -m brain.server --mode show
```

```
& "$env:JAVA_HOME\bin\java" -jar world\world-view\target\world-view.jar
```
