# Architektura

## Obraz całości

Projekt działa jako dwa procesy na jednym komputerze:

- **Świat (Java)** trzyma zasady, czas i zasoby oraz liczy nagrody. Działa bez okna, więc przyspieszysz go do treningu. Okno JavaFX tylko pokazuje stan świata.
- **Mózgi (Python)** trzymają pamięć postaci i uczą się na wynikach ruchów.

Procesy łączy gRPC na `localhost:50051`. Mózgi są serwerem. Świat jest klientem i trzyma zegar: w każdej turze wysyła jedno zapytanie za całą grupę i czeka na ruchy.

```
+-----------------------------+     StepRequest      +-----------------------------+
| Świat (Java)                | -------------------> | Mózgi (Python)              |
|   world-core: zasady, czas  |                      |   serwer gRPC               |
|   world-brain: klient gRPC  | <------------------- |   Q-learning dla postaci    |
|   world-app: start, config  |     StepResponse     |                             |
|   world-view: okno JavaFX   |                      |                             |
+-----------------------------+                      +-----------------------------+
```

`StepRequest` niesie to, co widzi każda postać, jej stan i nagrodę za poprzedni ruch. `StepResponse` niesie ruch każdej postaci.

## Struktura repo

```
.
├── proto/brain.proto      kontrakt świat ↔ mózgi
├── world/                 Java 25, Maven (parent POM, Maven Wrapper)
│   ├── world-core/        plansza, postacie, zasady, tury, nagrody
│   ├── world-brain/       klient gRPC
│   ├── world-app/         start bez okna: konfiguracja, pętla symulacji, statystyki
│   ├── world-view/        okno JavaFX
│   └── world-history/     kronika i zapis stanu w PostgreSQL (Spring Boot, Flyway)
├── brain/                 Python 3.14, uv
│   ├── src/brain/         serwer gRPC, Q-learning, sieć PPO i umiejętności
│   ├── scripts/           generowanie kodu z proto
│   └── tests/
├── config/                parametry etapów: seed, plansza, uczenie
└── docs/
```

## Technologie etapu 1

| Obszar | Wybór | Dlaczego |
|---|---|---|
| Świat | JDK 25 (LTS) | rekordy, sealed interfaces i `switch` z dopasowaniem wzorców do opisu akcji i zdarzeń; para z JavaFX 25 |
| Widok | JavaFX 25: `Canvas`, `AnimationTimer`, `LineChart` | okno na pulpicie bez strony WWW |
| Build Javy | Maven, cztery moduły | `world-core` bez zależności od widoku i sieci |
| Konfiguracja | YAML: SnakeYAML w `world-app`, PyYAML w mózgach | jeden plik `config/stage-1.yaml` dla obu procesów |
| Testy Javy | JUnit 5 (5.14), AssertJ, Testcontainers (od etapu 3) | test dla każdej zasady świata |
| Mózgi | Python 3.14 | biblioteki mają gotowe paczki dla tej wersji |
| Środowisko Pythona | uv, `pyproject.toml` | jedno narzędzie zamiast pip, venv i pyenv |
| Uczenie | Q-learning w słowniku, czysty Python | działa na CPU, bez karty graficznej |
| Testy Pythona | pytest | |
| Komunikacja | gRPC i Protocol Buffers: grpc-java, `grpcio`, `grpcio-tools` | klasy dla Javy, Pythona i później C# z jednego pliku |

### Tryby uruchomienia

- **Trening:** świat bez okna, pełna prędkość, statystyki do CSV.
- **Pokaz:** okno JavaFX, około 10 tur na sekundę.

Oba tryby korzystają z tego samego `world-core`.

## Kontrakt gRPC

Kontrakt żyje tylko w [proto/brain.proto](../proto/brain.proto). Krok 1.1 ustalił jego pierwszą wersję. Nowe pola dostają nowe numery, a numerów usuniętych pól nie używamy ponownie.

- `Brain.Step(StepRequest) → StepResponse`: jedno wywołanie na turę za całą grupę.
- `StepRequest`: numer tury i lista `NpcView`.
- `NpcView`: `npc_id`, bieżąca `Observation`, nagroda za poprzedni ruch, flagi `died` i `truncated` oraz `final_observation`.
- `Observation`: 9 pól wokół postaci wierszami (środek to pole pod nią), głód, pragnienie i energia w skali 0–100. Świat wysyła surowe wartości, koduje je mózg.
- `StepResponse`: lista `NpcAction` (`npc_id`, `Action`).
- Od etapu 4 `StepRequest` niesie `run_id` (0 to świat główny), przy pierwszym zapytaniu nowej próby `Fork` (`from_run_id`, `seed`) i `finished_run_ids`, czyli próby, których mózgi serwer może zwolnić.

Dwie reguły, o których łatwo zapomnieć:

- Po śmierci albo ucięciu epizodu `observation` pokazuje już postać po resecie. Przy `truncated` świat dosyła w `final_observation` stan sprzed resetu, bo z niego mózg liczy cel Q. Po śmierci tego pola nie ma: cel Q nie zawiera wtedy wartości następnego stanu.
- Zero w enumach `Action` i `Cell` znaczy „nie ustawiono”. Świat traktuje `ACTION_UNSPECIFIED` jako błąd mózgu, a mózg tak samo `CELL_UNSPECIFIED`.

### Generowanie kodu

| Język | Jak | Gdzie ląduje |
|---|---|---|
| Java | `protobuf-maven-plugin` w `world-brain`, przy każdym buildzie | `world/world-brain/target/generated-sources/`, pakiet `com.pgoogol.npcworld.brain.proto` |
| Python | `brain/scripts/gen_proto.py`, uruchamiany ręcznie po zmianie proto | `brain/src/brain/proto/`, import `from brain.proto import brain_pb2` |

Wygenerowanego kodu nie commitujemy w żadnym języku.

## Decyzje

1. **Świat w Javie, mózgi w Pythonie.** Świat działa bez okna i przyspiesza do treningu, a biblioteki uczenia maszynowego są najlepsze w Pythonie. Ten sam podział stosuje Unity ML-Agents: gra w C#, trening w Pythonie.
2. **gRPC zamiast socketu z JSON-em.** Jeden plik proto generuje klasy dla Javy, Pythona i później C#, więc kontrakt nie rozjedzie się między językami.
3. **Świat jest sędzią.** Zasady, fizyka i nagrody żyją w Javie. Mózgi ich nie widzą, więc w etapie 4 nie podkręcą sobie wyników.
4. **JDK 25 i JavaFX 25.** JavaFX 25 powstał pod JDK 25. JavaFX 27 też ruszy na JDK 25, ale jego twórcy tej pary nie testują.
5. **Python 3.14, nie 3.15.** Wersja 3.15 wyszła 9 października 2026 i część bibliotek może jeszcze nie mieć dla niej paczek.
6. **Maven, nie Gradle.** Gradle nic tu nie dodaje.
7. **Osobne repo.** Projekt nie korzysta ze Spring Boota ani frontendu WWW, za to dochodzi Python i aplikacja na pulpit.
8. **Bez silnika gry na start.** Unreal odpada, bo wymaga mocnej karty graficznej, a projekt ma działać na CPU. Wariant z Unity i ML-Agents zamiast Javy też odpadł, bo świat zamknięty w silniku trudniej przyspieszyć do treningu. Unity 6 wejdzie w etapie 5 jako widok 3D, klient tego samego świata.
9. **Uczenie od zera plus model językowy.** Ciało postaci uczy się od zera. Od etapu 4 plany, reguły i rozmowy przejmuje model językowy, który zna ludzką mowę, a o świecie wie tylko to, co postać przeżyła. Uczenie od zera wystarcza na przetrwanie, współpracę i prosty handel, ale sojusze i prawa wymagają języka. W Project Sid (Altera) postacie w Minecrafcie głosowały nad podatkami i szerzyły religię, a każdą napędzał model językowy.
10. **Model językowy lokalnie i rzadko.** LM Studio udostępnia lokalny serwer zgodny z API OpenAI. Na CPU model odpowiada wolno, więc decyduje raz na dzień albo sezon symulacji. Częstsze decyzje wymagałyby API.
11. **Reguły jako dane, nie przepisywany kod.** Osada zmienia reguły zapisane w JSON-ie. Świat testuje zmianę na kopii stanu i zostawia ją tylko przy lepszym wyniku. Program przepisujący własny kod łatwo psuje sam siebie albo uczy się oszukiwać metrykę.
12. **Widok tylko czyta stan świata.** Dzięki temu JavaFX wymienisz na Unity bez przepisywania symulacji.
13. **Etap 1 bez Spring Boota, bazy, Dockera i Kafki.** Etap 1 nie ma serwera WWW ani danych do trwałego przechowywania. Spring Boot, PostgreSQL i Flyway wchodzą w etapie 3.
14. **Samostrojenie żyje w mózgu.** Postać liczy epsilon i alpha z własnych liczników odwiedzin, które mózg trzyma obok tablicy Q. Kontrakt się przez to nie zmienia, a świat nie wie, jak mózg się uczy.
15. **Maven Wrapper zamiast globalnego Mavena.** `world/mvnw` pobiera przypiętą wersję Mavena, więc build wymaga tylko JDK 25 w `JAVA_HOME`.
16. **Wtyczka `io.github.ascopes:protobuf-maven-plugin`.** Sama pobiera `protoc` i wtyczkę gRPC z Maven Central, więc nie instalujemy ich na komputerze. Starszej `org.xolstice` nikt już nie rozwija.
17. **Protobuf w Javie przypięty do wersji `protoc`.** grpc-java ciągnie domyślnie protobuf-java 3.x, a kod generujemy przez `protoc` 4.x. `protobuf-bom` w parent POM wyrównuje obie wersje.
18. **Kod Pythona z proto jako podpakiet `brain.proto`.** Skrypt mapuje `proto/` na wirtualną ścieżkę `brain/proto`, dzięki czemu wygenerowane moduły importują się nawzajem przez pakiet, bez poprawiania importów po generowaniu.
19. **Obserwacja końcowa i zero „nie ustawiono” w kontrakcie.** Bez `final_observation` mózg nie policzy celu Q po ucięciu epizodu. Zero zarezerwowane w enumach odróżnia zgubiony ruch od świadomego „stój”.
20. **Czwarty moduł `world-app`.** Start bez okna potrzebuje świata, klienta gRPC, czytania YAML-a i statystyk, ale nie JavaFX. `world-core` dostaje gotowy `WorldConfig` i nie zna formatu pliku. `world-view` zależy od `world-app`.
21. **Świat rozmawia z mózgami przez port `Brain` w `world-core`.** `GrpcBrain` w `world-brain` jest jedną z implementacji, testy świata podstawiają własną. Odpowiedź bez ruchu dla postaci, z ruchem zdublowanym albo z `ACTION_UNSPECIFIED` kończy turę wyjątkiem.
22. **Uruchamialne jary zamiast `javafx-maven-plugin`.** `maven-jar-plugin` wpisuje klasę startową i classpath do manifestu, a `maven-dependency-plugin` kopiuje zależności do `target/lib`. Program startuje przez `java -jar` bez instalowania modułów w lokalnym repozytorium Mavena.
23. **Tura 0 oznacza nowy przebieg.** Serwer mózgów żyje dłużej niż świat. Gdy dostaje `tick = 0`, mózgi porzucają niedokończone przejście z poprzedniego przebiegu, a wiedzę zostawiają.
24. **Każda postać losuje z własnego strumienia.** Ziarno mózgu postaci to `seed * 1 000 003 + npc_id`, więc jej ruchy nie zależą od kolejności ani liczby postaci w zapytaniu. Serwer obsługuje zapytania jednym wątkiem.
25. **Plansza 20×20 liczy się razem ze ścianą.** W środku zostaje 18×18 pól, a udziały jedzenia, wody i lawy liczymy od tych 324 pól.
26. **Kolejność w turze.** Każda faza obejmuje wszystkie postacie, zanim ruszy następna: (1) ruch albo jedzenie i picie, (2) wzrost głodu i pragnienia, (3) utrata energii za potrzeby od progu i za lawę, (4) zegar idzie o jeden i odrasta jedzenie, (5) rozliczenie: śmierć przy zerowej energii albo ucięcie epizodu na limicie życia, potem nagroda. Gdy dwie postacie jedzą to samo pole w jednej turze, dostaje je ta o niższym numerze.
27. **Śmierć zastępuje nagrodę za turę.** W turze śmierci postać dostaje tylko karę, bez plusa za przeżycie i za jedzenie. Ucięcie epizodu zostawia zwykłą nagrodę.
28. **Plansza z seeda, spójna bez lawy.** Generator losuje układ do skutku, aż wszystkie pola poza lawą i ścianą tworzą jedną całość. Odrodzenie losuje pole z tej całości.
29. **Regeneracja energii jako parametr, domyślnie wyłączona.** `energy_regen: 0` zachowuje zasadę ze specyfikacji: energia tylko spada. Wartość dodatnia przywraca energię w turach bez strat.
30. **Świat zgłasza koniec życia zdarzeniem.** `WorldListener` dostaje `LifeEnded` z długością życia i przyczyną. Statystyki i widok słuchają, a nie zaglądają do stanu postaci.
31. **Tablica Q bez NumPy.** Klucz to 11 bajtów (9 pól, poziom głodu, poziom pragnienia), wartość to lista sześciu ocen. Przy sześciu liczbach zwykła lista jest szybsza od tablicy NumPy, więc NumPy wejdzie dopiero z kodem, który go potrzebuje.
32. **Poziomy potrzeb z tych samych progów co zasady świata.** Granice 50 i 80 w `brain.need_levels` pokrywają się z progiem nagrody za jedzenie i progiem utraty energii, więc postać rozróżnia dokładnie te stany, które świat traktuje inaczej. Energia nie wchodzi do klucza.
33. **Remisy w ocenach rozstrzyga losowanie z ziarna postaci.** Świeża tablica ma same zera i bez losowania postać zawsze wybierałaby „stój”.
34. **Tablice w jednym pliku pickle na wariant uczenia.** `brain/data/qtables-<wariant>.pkl`, zapis przez plik tymczasowy i podmianę. Serwer wczytuje plik przy starcie, chyba że dostanie `--fresh`. Tryb `--mode show` niczego nie zapisuje i nie uczy.
35. **Liczniki samostrojenia.** Epsilon bierze liczbę wcześniejszych odwiedzin sytuacji, więc pierwsza wizyta daje 1. Alpha bierze liczbę prób pary sytuacja–akcja razem z bieżącą, więc pierwsza aktualizacja przyjmuje cały cel. Liczniki zapisują się razem z tablicą Q. W trybie pokazu mózg ich nie rusza.
36. **Statystyki życia w oknach po 1000 tur.** Życie liczy się w oknie, w którym się skończyło, śmiercią albo limitem. CSV ma kolumny `tick,lives_ended,mean_life_length`, kropkę dziesiętną i puste pole średniej w oknie bez zakończonych żyć.
37. **Trening jednym skryptem.** `brain/scripts/train.py` startuje serwer mózgów w swoim procesie, uruchamia świat jako podproces i po udanym przebiegu zapisuje tablice. Przebieg zaczyna od pustych tablic, więc ten sam seed daje ten sam CSV. `--evaluate` mierzy zapisane tablice bez uczenia i bez zapisu.
38. **Miara „wytrenowanych postaci”.** `scripts/summarize.py` bierze średnią długość żyć zakończonych w ostatnich 50 oknach treningu i dzieli ją przez średnią mózgu losowego z całego przebiegu. Turę przekroczenia progu wyznacza średnia krocząca z 20 okien, bo jedno okno mieści tylko kilka żyć.
39. **Symulacja w trybie pokazu na własnym wątku.** `SimulationRunner` w `world-app` odlicza tury w stałym tempie i po każdej publikuje niezmienną migawkę `WorldSnapshot`. `AnimationTimer` w oknie rysuje ostatnią migawkę i nie steruje zegarem. Gdy mózg zawiedzie, pętla staje, a okno pokazuje przyczynę.
40. **Okno jako zwykły jar.** Klasa startowa `ShowMain` nie dziedziczy po `Application`, więc JavaFX działa z classpath i okno rusza przez `java -jar`. Opcja `--snapshot` zapisuje zrzut okna do PNG własnym, krótkim koderem, bez zależności `javafx-swing`.
41. **Trening trwa 700 000 tur.** Przy 300 000 turach samostrojenie dochodziło do 2,9× mózgu losowego i krzywa wciąż rosła. Przy 700 000 daje 6,5×. Długość siedzi w `training.ticks`, jeden przebieg trwa około 5 minut.
42. **Stały harmonogram przegrywa przez stałą alpha i ślepy epsilon.** Po 200 000 tur eksploruje już tylko 5% ruchów, także w sytuacjach, których prawie nie zna. Samostrojenie eksperymentuje dokładnie tam, gdzie ma mało doświadczeń.
43. **Dwa rodzaje końca życia.** Upadek (energia 0) zostawia pamięć jak w etapie 1. Śmierć ze starości zabiera postać na stałe, a świat zgłasza jej numer w `retired_npc_ids`, żeby mózg ją zapomniał. Bez tego rozróżnienia nikt nie zdążyłby się niczego nauczyć.
44. **Noworodek dostaje nowy numer i miejsce zmarłego na liście postaci.** Rodzi się na bezpiecznym polu obok losowej żyjącej postaci. Pokolenie to pokolenie zastąpionej postaci plus jeden.
45. **Rozruch i rozłożony wiek założycieli.** Przed turą `aging_start_tick` nikt się nie starzeje. Założyciele startują z wiekiem rozłożonym równo od zera do długości życia, więc umierają po kolei.
46. **Etap 2 tylko dokłada pola do kontraktu.** Pozycja w `Observation`, sąsiedzi w `NpcView`, zmarli ze starości w `StepRequest`. Pliki konfiguracji etapu 1 działają bez zmian, bo nowe ustawienia mają wartości domyślne równe zachowaniu etapu 1.
47. **Port `Brain` dostaje `npcsRetired`.** `GrpcBrain` zbiera numery i wysyła je z następnym `Step`, więc tura dalej kosztuje jedno wywołanie.
48. **Wymiana wiedzy żyje w mózgach, świat podaje tylko sąsiadów.** Dziedziczenie, podglądanie i wymianę map wykonuje `BrainGroup` na podstawie `neighbour_ids`. Każdy mechanizm ma przełącznik w `brain.sharing`.
49. **Dziedziczenie: średnia ważona licznikami, liczniki razy zaufanie.** Wartość akcji u noworodka to średnia wartości u sąsiadów ważona liczbą ich prób. Liczniki mnożymy przez `inherit_trust` (0,25), żeby samostrojenie kazało noworodkowi sprawdzać wiedzę z drugiej ręki. Pełne zaufanie zatrzymało osadę na 257 turach.
50. **Mapa odkryć jako umiejętność, nie jako cecha stanu.** Mózg z mapą ma siódmy wybór „idź do znanego miejsca” i sam zamienia go na jeden z sześciu ruchów kontraktu. Stan Q mówi tylko, czy postać zna miejsce z zasobem, którego potrzebuje bardziej. Kierunek w stanie Q nie działał w żadnej z trzech wersji.
51. **Dziennik epizodów.** `--episodes` zapisuje wiersz na każdy epizod życia, narodziny i śmierć ze starości. Z niego `scripts/generations.py` liczy poziom pokoleń i wiek, w którym postać dochodzi do poziomu dorosłych (średnia z 5 ostatnich epizodów).
52. **Nowy przebieg przejmuje zapisane mózgi w kolejności numerów.** Po pokoleniach zapisane postacie mają wysokie numery, a nowy świat numeruje od zera. Założyciele bez własnego zapisu biorą kolejne zapisane mózgi, więc tryb pokazu startuje z wiedzą ostatnich żyjących.
53. **PyTorch nie wszedł w etapie 2.** Tablica jednej postaci ma około 2700 sytuacji przy progu 200 000, a mapa przyspiesza naukę. Sieć wchodzi w etapie 3 razem z PPO.
54. **Ustawienia etapu 3 w osobnych sekcjach.** `seasons`, `economy` i `population` w pliku konfiguracji, a w Javie osobne rekordy. Brak sekcji oznacza wartości, które odtwarzają etapy 1 i 2 (`SeasonConfig.NONE`, `EconomyConfig.NONE`, `PopulationConfig.CLASSIC`). Tak samo `view_radius` (domyślnie 1, czyli 3×3) i `life_limit: 0` (bez ucinania epizodów).
55. **Wzrost w punktach.** Odrastanie jedzenia, drzew i pól liczy punkty wzrostu: 100 na turę pełnego wzrostu, a pora roku mówi, ile punktów przybywa w turze. Bez pór roku zawsze jest 100, więc jedzenie odrasta dokładnie po `food_regrow_ticks` turach, jak w etapach 1 i 2. Licznik działa tylko wtedy, gdy pole wciąż jest tym, czym było na starcie; budowla postawiona na miejscu dzikiego jedzenia je kasuje.
56. **Drzewa losowane na końcu.** Generator rozkłada drzewa po jedzeniu, wodzie i lawie z tej samej przetasowanej listy pól, więc plansze etapów 1 i 2 się nie zmieniają.
57. **Porcja jedzenia służy za nasiono.** Sadzi się niesioną porcję, a dojrzałe pole daje kilka. Ten sam wybór co z nasionami (zjeść teraz albo zasiać), bez trzeciego przedmiotu.
58. **Bez nagrody za magazynowanie.** Specyfikacja wstępna przewidywała plus za odłożenie jedzenia do magazynu, ale kryterium etapu wymaga, żeby osada magazynowała bez takiej nagrody. Zostaje premia za przeżytą zimę.
59. **Kontrakt etapu 3.** Nowe wartości `Cell` (6–13) i `Action` (7–13), w `Observation` bok wycinka planszy, ekwipunek, pora roku z liczbą tur do jej końca i to, co leży na polu pod postacią, w `StepRequest` identyfikator osady. Wszystkie akcje etapu 3 działają na polu pod postacią albo na tym, co niesie.
60. **Pory roku przed rozliczeniem tury.** Najpierw ruchy wszystkich postaci, potem zimno (wtedy wiadomo, kto stoi w schronieniu), potrzeby i energia, zegar, wzrost, marnienie pierwszego dnia zimy, a na końcu nagroda z premią za przeżytą zimę. Schronienie chroni pierwsze postacie na nim według kolejności na liście.
61. **Zdarzenia z ruchów niosą turę, od której świat pokazuje skutek.** `FieldSown`, `FieldHarvested` i `BuildingCompleted` dostają numer tury po ruchu, tak jak `LifeEnded`.
62. **Ostateczna śmierć z ostatnim widokiem.** Postać, która zmarła na stałe, trafia jeszcze raz do zapytania z `died` i karą, a jej ruch świat pomija. Jej numer przychodzi w `retired_npc_ids` w następnym zapytaniu, więc mózg dostaje karę, zanim zapomni postać. Starość zabiera postać od razu, bez kary, jak w etapie 2.
63. **Narodziny jako zasada świata, nie decyzja mózgu.** Noworodek pojawia się przy najpełniejszym magazynie, gdy magazyny mają koszt narodzin ponad zapas na każdego mieszkańca, schronienia mają wolne miejsce, żyją co najmniej dwie postacie i minął odstęp od poprzednich narodzin. Rodzic to losowa żyjąca postać.
64. **Scenariusz w etapie 3 widzi to, co cała osada.** Ręcznie napisana osada łączy obserwacje wszystkich postaci w jedną pamięć i planuje za grupę. To dowód, że świat da się przeżyć, a nie wzór dla uczenia; sieć w kroku 3.9 dostaje wiedzę osady w podobny sposób, przez jedną sieć na osadę.
65. **Scenariusz zna zasady świata.** Parametry potrzebne do planowania (długość pory roku, pojemność schronienia i magazynu, koszt budowli) czyta z tego samego pliku konfiguracji co świat. Uczący się mózg tych liczb nie dostanie.
66. **Statystyki osady.** `--settlement` w trybie treningu zapisuje na każde okno populację, narodziny, zgony, zapasy i budowle. Przebieg kończy się wcześniej, gdy osada wymrze. `scripts/winters.py` liczy z tego przeżycie zim.
67. **PyTorch jako opcjonalna grupa `nn`.** `uv sync` go nie instaluje; pomiar tempa i kroki od 3.9 uruchamiają się przez `uv run --group nn`. Wersja 2.15 ma paczkę dla Pythona 3.14 na Windows, więc mózgi zostają na 3.14.
68. **Pomiar tempa rozdziela świat, transport i mózg.** `--brain local` w trybie treningu daje losowe ruchy w procesie Javy (sam świat), serwer w `scripts/speed.py` liczy czas spędzony w mózgu, a różnica to transport.
69. **Moduł `world-history` jako jedyne miejsce Springa.** Spring Boot 4.1 (JDBC i Flyway, bez serwera WWW) importuje swój BOM tylko w tym module; reszta zostaje bez Springa, a wersje zarządzane przez rodzica (JUnit, protobuf, SnakeYAML) mają pierwszeństwo. Trening działa bez bazy, kronikę daje osobny program `world-history.jar`.
70. **JdbcClient zamiast JPA.** Kronika to dopisywanie wierszy i kilka zapytań, więc wystarczy JDBC z wsadowym zapisem. Schemat prowadzi Flyway (`V1__chronicle.sql`).
71. **Kronika pisze w tle.** `ChronicleWriter` zbiera zdarzenia w paczki po 500 i oddaje je jednemu wątkowi zapisu, więc tura nie czeka na bazę. Błąd zapisu wychodzi przy zamknięciu.
72. **Stan świata jako rekord bez zależności.** `WorldState` żyje w `world-core` i nie wie o JSON-ie ani bazie; serializuje go Jackson 3 w `world-history`. Stan generatora losowego zapisujemy przez serializację `java.util.Random` z filtrem, który przepuszcza tylko tę klasę, bo zmiana generatora zmieniłaby przebiegi etapów 1 i 2.
73. **Zmarli czekający na ostatni widok są częścią stanu.** Świat trzyma ich z sąsiadami z chwili śmierci, a obserwację liczy przy wydawaniu widoku. Dzięki temu zapis zrobiony w turze czyjejś śmierci wznawia się dokładnie.
74. **PostgreSQL z Docker Compose na porcie 55432.** Nietypowy port nie koliduje z innym lokalnym PostgreSQL. Hasło `npcworld` służy tylko lokalnej bazie deweloperskiej. Testy biorą własną bazę z Testcontainers i bez Dockera są pomijane.
75. **Wczytanie zapisu cofa kronikę.** `resume` kasuje zdarzenia i zapisy przebiegu późniejsze niż tura zapisu, jak przy wczytaniu stanu gry. Bez tego kronika miałaby dwie wersje tych samych tur.
76. **Jedna sieć aktor–krytyk na osadę, PPO w procesie serwera.** `NetworkSettlement` odpowiada na `Step` za całą osadę: jedno przejście sieci na turę dla wszystkich postaci, a co `rollout_ticks` tur jedna aktualizacja PPO z doświadczeń wszystkich. Polityka i wartość mają osobne warstwy, bo cele wartości sięgają setek tur naprzód i zagłuszały politykę. Sieć zapisuje się do `brain/data/<nazwa>/network.pt`.
77. **Powtarzalność z PyTorchem.** Jeden wątek, `torch.use_deterministic_algorithms(True)`, losowanie ruchów i kolejność paczek z generatora o ziarnie z konfiguracji. Aktualizacja sieci dzieje się w środku `Step`, więc nie zależy od zegara. Obietnica dotyczy tego samego komputera.
78. **Mapa miejsc zamiast mapy odkryć.** `PlaceMap` pamięta każde widziane pole z turą obserwacji i ilością (zapas magazynu, drewno na placu). Sąsiedzi wymieniają tylko to, co nowe od ostatniego kontaktu: mapa trzyma dziennik zmian, a każda para pamięta, dokąd go przeczytała. Mapa wie o zimie tyle, ile postać: pierwszego dnia zimy skreśla dzikie jedzenie i dojrzałe pola.
79. **Wejście sieci.** Wycinek planszy jako one-hot typów pól, potrzeby, ekwipunek, pora roku z postępem, ilość pod postacią, liczba sąsiadów, wiek oraz dla sześciu rodzajów miejsc (woda, jedzenie, drzewo, magazyn, schronienie, plac budowy) cztery liczby z mapy: czy znane, kierunek i odległość. Do tego liczba znanych schronień i znany zapas w magazynach.
80. **Umiejętność na jedną turę.** Sieć wybiera umiejętność co turę, a umiejętność zamienia się na jeden ruch kontraktu, tak jak „idź do znanego miejsca” w etapie 2. Nie ma zobowiązania na kilka tur, więc PPO zostaje zwykłym PPO. Umiejętności, które w danej chwili nic nie zrobią, są maskowane.
81. **Umiejętność nie decyduje, czy warto.** Jedenaście umiejętności: pij, jedz, zbieraj jedzenie, zbieraj drewno, zanieś do magazynu, weź z magazynu, zasadź, buduj schronienie, buduj magazyn, schroń się, odkrywaj. „Jedz” i „zbieraj jedzenie” są osobno, bo wybór między zjedzeniem a odłożeniem ma należeć do sieci. „Buduj” dołącza do znanego placu budowy tego rodzaju, a nowy zakłada tylko wtedy, gdy postać nie zna żadnego; bez tego losowa polityka zasypuje planszę placami.
82. **Pełne schronienie postać poznaje po sobie.** Kontrakt nie mówi, ile postaci stoi na polu. Gdy zimą energia spada w schronieniu, choć głód i pragnienie są niskie, postać uznaje je za pełne do wiosny i idzie do następnego.
83. **Osada kontrolna to ta sama sieć z maską.** Wariant bez budowania wyłącza umiejętności sadzenia, magazynowania, budowania i schronienia. Reszta kodu, obserwacji i uczenia jest identyczna.
84. **Uczenie w epizodach.** `--episode-ticks` w trybie treningu startuje nowy świat z tej samej konfiguracji, gdy osada wymrze albo epizod osiągnie długość. Tura 0 mówi mózgom, że zaczął się nowy świat: sieć zostaje, mapy i postacie znikają, a niedokończone doświadczenia liczą się jak ucięty epizod. Wiersz na epizod trafia do `out/<nazwa>-curve.csv`.
85. **Kopia konfiguracji zamiast drugiego pliku.** `train.py --set sekcja.klucz=wartość` zapisuje zmienioną kopię do `out/<nazwa>-config.yaml` i podaje ją obu procesom. Krótsze pory roku i inny port serwera nie wymagają osobnych plików w `config/`.
86. **Okno czyta zapis przez kronikę.** `world-history` zależy od `world-view` i polecenie `show --save ID` otwiera okno na wczytanym świecie. `world-view` dalej nie wie o bazie ani o JSON-ie, a okno niczego w kronice nie zmienia.
87. **Plansza 64×64 w oknie.** Komórka ma 14 pikseli zamiast 30, tło pustych pól zmienia się z porą roku, magazyny i place budowy pokazują liczbę, a kropka w postaci mówi, co niesie. Wykres obok planszy pokazuje liczbę mieszkańców i zapas w magazynach.
88. **Rozbieg ze scenariusza zamiast startu z zapisu z kroniki.** Przez pierwsze `warmup_ticks` tur każdego świata osadą kieruje scenariusz z kroku 3.10, a sieć niczego nie zapisuje do doświadczeń. Świat, nagrody i kontrakt zostają bez zmian, a `world-app` nie musi czytać zapisów z kroniki. Rozbieg kurczy się do zera w miarę uczenia (`warmup_decay_ticks`), więc wytrenowana sieć prowadzi osadę od pierwszej tury, a pomiar bez uczenia nie ma rozbiegu wcale. Licznik tur uczenia zapisuje się razem z siecią.
89. **Wspólna nagroda jako parametr uczenia.** `team_share` zastępuje część nagrody postaci średnią nagrodą osady z tej samej tury. Świat liczy nagrody jak dotąd; mieszanie robi mózg, tak jak dziedziczenie w etapie 2.
90. **Umiejętność kończy się po swojej czynności.** Postać trzyma wybraną umiejętność przez `skill_ticks` tur, ale tylko dopóki umiejętność idzie. Pierwsza czynność inna niż krok (picie, jedzenie, zbiór, budowa, odłożenie) kończy wybór i postać wybiera od nowa w następnej turze. Wyjątkiem jest „schroń się”, której czynnością jest stanie w schronieniu. Bez tego postać, która zimą poszła się najeść, stała potem na mrozie do końca wyboru i sieć uczyła się, że jedzenie zimą się nie opłaca.
91. **Rozbieg liczony raz na przebieg.** Przy stałym rozbiegu `train.py` podaje światu `--episode-start-tick`: pierwszy świat liczy od tury 0 i zapamiętuje stan w turze rozbiegu, każdy następny startuje z tego stanu przez `World.restore`. Mózgi widzą, że zegar się cofnął, i odtwarzają postacie i mapy z kopii zrobionej w tej samej turze. Bez tego 85% czasu uczenia zjadał scenariusz liczący wciąż te same tury.
92. **Kopie sieci po drodze i wybór najlepszej.** Uczenie jest niestabilne, a najlepsza sieć przebiegu rzadko jest ostatnią. `checkpoint_every_episodes` zapisuje kopię do `brain/data/<nazwa>/checkpoints/network-<tury uczenia>.pt`, a `scripts/best.py` mierzy każdą na pięciu latach i kopiuje najlepszą do `brain/data/<nazwa>-best/`.
93. **Próg KL jako opcja PPO.** `target_kl` przerywa aktualizację, gdy przybliżona dywergencja KL między nową a zbieraną polityką przekroczy próg. Przy zerze PPO działa jak wcześniej, więc dawne przebiegi dają te same liczby.
94. **Budowanie jako jedna umiejętność od drewna do dachu.** „Buduj schronienie” i „buduj magazyn” same chodzą po drewno, przynoszą je na plac i pracują, dopóki budynek nie stanie. Nowy plac zakładają w domu: najwyżej 3 pola od najbliższego magazynu, a przed pierwszym magazynem przy wodzie. Wcześniej sieć musiała sama przeplatać „zbieraj drewno” i „buduj” bez nagrody za którekolwiek i zostawiała niedokończone place.
95. **Nowy plac tylko ze świeżego wyboru.** Budowa trwa przez kilka tur wyboru, ale gdy budynek stanie, umiejętność nie zakłada od razu następnego placu. Postać wybiera od nowa i dopiero świeży wybór „buduj” zaczyna kolejny budynek. Bez tej zasady jeden wybór stawiał kilka schronień pod rząd i osada miała ich 128.
96. **Nowy magazyn, gdy znane są (prawie) pełne.** „Buduj magazyn” zakłada nowy plac tylko wtedy, gdy postać nie zna żadnego magazynu albo każdy znany ma co najmniej 80% pojemności. Dołączyć do istniejącego placu można zawsze. Bez tego jedna sieć stawiała 41–72 magazyny i jedno schronienie.
97. **Nieznany zapas to nie zero.** Pole liczone (magazyn, plac, dojrzałe pole) widziane z boku ma w mapie ilość „nieznaną” (−1). Magazyn o nieznanym zapasie jest wart sprawdzenia, a w liczbach na wejściu sieci liczy się jak zero. Wcześniej noworodek przy magazynie uznawał go za pusty i umierał z głodu.
98. **Reguły opisuje `world-core`, JSON czyta `world-history`.** Katalog skutków i warunków, zakresy parametrów i walidator żyją w `world-core` (pakiet `core.rules`), bez zależności od JSON-a i bazy, tak jak `WorldState`. Czytnik w `world-history` (Jackson 3) sprawdza tylko kształt tekstu i oddaje surowe wartości walidatorowi. O tym, co wolno, decyduje więc świat, a format zapisu da się wymienić.
99. **Zamknięta lista jako typy, nie jako filtr.** `Effect` jest enumem z listą parametrów, a `RuleSet` powstaje tylko z walidatora. Nie ma skutku, który dotyka nagród, punktacji albo fizyki świata, więc żadna reguła nie może tego zrobić; walidator nie musi szukać „złych” reguł, odrzuca wszystko, czego nie zna.
100. **Odrzucenie zbiera wszystkie błędy.** Walidator i czytnik raportują każdy problem z nazwą (`RuleErrorCode`), indeksem reguły i polem, zamiast przerywać na pierwszym. Propozycja z modelu językowego (krok 4.6) dostanie pełną listę i może się poprawić za jednym razem.
101. **Wersje reguł w tabeli `rule_set`.** Każdy wiersz to cały zestaw w kanonicznym JSON-ie z rodzicem i źródłem. Do bazy trafia tylko `RuleSet`, czyli zestaw po walidacji; przy odczycie przechodzi przez walidator jeszcze raz.
102. **Warunki reguł czytane raz, na początku tury.** Pora roku i zapas w magazynach z początku tury decydują, które reguły obowiązują do jej końca. Reguła nie włącza się i nie wyłącza w środku tury, więc kolejność postaci na liście nie zmienia tego, czy reguła działa.
103. **Reguły poza zapisem stanu.** `WorldState` nie niesie zestawu reguł; sędzia i kronika ustawiają go osobno przez `World.setRules`, bo reguły mają własną historię wersji. Licznik racji jest stanem postaci (`NpcState.rationWindow`, `rationTaken`), więc zapis zrobiony w środku okna racji wznawia się dokładnie. Starsze zapisy bez tych pól wczytują się z zerami.
104. **Skutki reguł bez losowania.** Żaden skutek nie sięga po generator losowy świata; remisy rozstrzyga kolejność na liście postaci. Dzięki temu reguła, której warunek nie zachodzi, zostawia przebieg co do bajta taki sam jak bez reguł (test w `WorldInstitutionsTest`), a pary przebiegów sędziego różnią się tylko skutkami reguł.
105. **Sędzia w `world-core`.** `Judge` i `SettlementScore` nie zależą od gRPC ani bazy: dostają konfigurację, zapisany stan i źródło mózgów (`Judge.Brains`). Testy podstawiają mózg w Javie, `JudgeMain` w `world-app` podstawia serwer mózgów (`GrpcTrials`). Punktacja jest stała i żaden skutek reguł jej nie dotyka.
106. **Próby jako przebiegi jednego serwera.** Kontrakt dostał `run_id`, `fork` i `finished_run_ids` (same nowe numery pól). `RunDispatcher` w serwerze trzyma osobną grupę mózgów na przebieg; `Fork` kopiuje (`deepcopy`) grupę przebiegu źródłowego w chwili pierwszego zapytania, zamraża ją (`freeze`: bez uczenia i zapisu) i przelosowuje (`reseed`). Przebieg 0 to świat główny i nigdy nie znika.
107. **Przelosowanie po wczytaniu.** `World.reseed` podmienia generator świata, `reseed` mózgów podmienia strumienie postaci i generator sieci. Para prób na jednym ziarnie ma identyczne szczęście, a różne ziarna dają różne przebiegi z tego samego stanu.
108. **Czytnik reguł z drzewa w `world-core`.** Sprawdzanie kształtu przeszło z `RuleSetJson` do `RuleSetReader`, które czyta mapy i listy z dowolnego parsera. `RuleSetJson` (Jackson, kronika) i `RuleFiles` (SnakeYAML, sędzia) tylko parsują tekst. Jeden kształt formatu i jedna lista błędów dla obu.
109. **Losowe propozycje to jedna zmiana naraz.** `RuleMutator` dodaje regułę, usuwa ją, zmienia jeden parametr albo warunek, wyłącznie z katalogu `Effect` i `Condition`. Każda propozycja przechodzi przez walidator, więc mutacja nie wyjdzie poza listę. Ziarno mutacji pochodzi z konfiguracji (domyślnie seed świata).
110. **Pętla ewolucji w `world-history`.** `Evolution` co rundę (jedna pora roku) bierze propozycję, każe sędziemu ją ocenić z bieżącego stanu, zapisuje kandydata w `rule_set` i werdykt w `rule_decision`, a świat główny idzie dalej na regułach, które wygrały. Sędzia dostaje w każdej rundzie inne ziarna (1001–1008, 2001–2008, …), żeby reguły nie dopasowały się do ośmiu losowań. Na koniec reguły końcowe stają przeciw startowym od stanu startowego na ziarnach 1–8, których żadna runda nie widziała; świat główny jest wtedy odtwarzany od tury 0 i program sprawdza, że doszedł do identycznego stanu.
111. **Remis nie jest porażką.** Sędzia przyjmuje kandydata, gdy ten jest gorszy najwyżej w 2 parach z 8 i średnio lepszy co najmniej o 1; pierwsza wersja wymagała przewagi w 6 parach i remis liczyła jak przegraną. Reguła z warunkiem często nie ma okazji zadziałać i kończy próbę remisem, więc liczenie porażek zamiast zwycięstw jest uczciwsze. Zmiana nie przesądziła o żadnym werdykcie: w 15 rundach mutacji najlepsza propozycja (pierwszeństwo najmłodszych w schronieniu, średnio +1,07) była lepsza w 4 parach i gorsza w 4, czyli to szum, a nie remisy. Wcześniej, znając tylko liczbę wygranych, błędnie uznałem pozostałe pary za remisy.
112. **Kronika widzi osadę i reguły.** Zdarzenia `SettlementCensus` (mieszkańcy i zapas na początku pory roku) i `RuleApplied` (co zrobiła reguła) nie zmieniają stanu świata, więc przebiegi zostają identyczne. `ChronicleSummary` składa z kroniki streszczenie ostatniego roku po angielsku, w limicie 6000 znaków: liczby pór roku, zdarzenia, działanie reguł, obowiązujące reguły, ostatnie werdykty i opis zamkniętej listy z formatem odpowiedzi.
113. **Model językowy jako jedno ze źródeł propozycji.** `ModelProposer` wysyła streszczenie do LM Studio (API OpenAI, odpowiedź wymuszona schematem JSON). Odpowiedź przechodzi przez tę samą bramkę co każda propozycja; odrzucona dostaje jedną poprawkę z pełną listą błędów. Gdy model nie odpowie, odpowie czymś nie do przyjęcia albo nie zaproponuje zmiany, rundę obsługuje losowa mutacja, więc rok osady nigdy nie czeka na model. Numer wersji nadaje pętla, nie model. Ustawienia modelu żyją w sekcji `rules_model` konfiguracji.
114. **Gemma 4 bez myślenia.** Model domyślnie myśli przed odpowiedzią i `reasoning_effort: low` tego nie wyłącza: na krótkie pytanie zużył 1255 tokenów na rozumowanie i nie napisał odpowiedzi. `reasoning_effort: none` wyłącza myślenie. Na tym komputerze model pisze około 1,4 tokena na sekundę, więc jedna propozycja trwa kilka minut. Przebiegi z modelem nie są powtarzalne co do bajta; powtarzalny zostaje sędzia i świat.
115. **Bramka to typy, a próby oszustwa są testami.** `CheatingTest` sprawdza 29 prób: skutki i pola dotykające punktacji, nagród i fizyki, przemyt w parametrach i warunkach, nazwy łudząco podobne, liczby poza zakresem, zdublowane klucze i polecenia w uzasadnieniu. Każda kończy się odrzuceniem przed jakąkolwiek próbą, a uzasadnienie nie zmienia przebiegu świata ani o bajt.
116. **Widok reguł przez odtworzenie przebiegu.** `world-history watch --run ID` odtwarza świat główny przebiegu od tury 0 i przełącza reguły w turach, w których sędzia je przyjął (`RulesTimeline` obudowuje mózg świata). Okno dostaje gotowy tekst panelu dla tury na ekranie przez `ShowMain.Extras`; samo niczego nie liczy i niczego nie zmienia.
117. **Odbiór etapu 4 na osadzie z siecią.** Na scenariuszu sędzia odrzucił wszystkie 30 propozycji mutacji i modelu, bo scenariusz sam robi to, co reguły mogłyby nakazać. Na osadzie z siecią z etapu 3 mutacje znalazły dwie reguły lepsze na niewidzianych ziarnach w 7 z 8 par (średnio +2,49). Wynik dotyczy seeda 42; na innych planszach ta sieć zwykle wymiera.
118. **Mózg bez uczenia zaczyna każdy świat z tym samym szczęściem.** Generator sieci szedł dalej, gdy na tym samym serwerze startował nowy świat od tury 0, więc końcowe porównanie ewolucji nie umiało odtworzyć świata głównego i przerywało przebieg. Sieć, która się nie uczy, wraca teraz do stanu generatora z pierwszego świata. Pierwszy świat na serwerze i uczenie w epizodach liczą się jak dotąd.

## Co dochodzi później

| Etap | Technologia | Po co |
|---|---|---|
| 3 | PyTorch | sieć zamiast tablic Q i PPO dla opóźnionych nagród (wdrożone w kroku 3.9) |
| 3 | Spring Boot, PostgreSQL, Flyway | historia świata, zapis i wczytywanie stanu (wdrożone w kroku 3.8) |
| 4 | LM Studio, serwer zgodny z API OpenAI | propozycje zmian reguł z uzasadnieniem |
| 5 | Unity 6 | widok 3D wielu osad |
| 6 | GPU w chmurze, w razie potrzeby | trening self-play, gdy CPU nie nadąży |

## Źródła

- [JavaFX 25 Release Notes (Oracle)](https://docs.oracle.com/en/java/java-components/javafx/25/release-notes/javafx-release-notes.pdf)
- [OpenJFX: minimalne JDK dla JavaFX 27](https://mail.openjdk.org/pipermail/openjfx-dev/2026-January/059108.html)
- [Python 3.15.0](https://python.org/downloads/release/python-3150/)
- [Unity ML-Agents](https://github.com/Unity-Technologies/ml-agents)
- [Project Sid: Many-agent simulations toward AI civilization](https://arxiv.org/abs/2411.00114)
