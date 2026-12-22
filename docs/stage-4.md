# Etap 4: Przepisywanie reguł

Status: ukończony. Wyniki są w sekcji „Wyniki i odbiór”.

## Cel

Osada sama poprawia swoje zasady i zostawia tylko te, które działają. Reguły są danymi, a nie kodem: osada proponuje zmianę, świat sprawdza ją na kopii i przyjmuje albo odrzuca.

## Co wynika z etapu 3

Plan opiera się na pomiarach z odbioru etapu 3 i z pomiaru na dziesięciu planszach (`scripts/seeds.py`, seedy 1–10 i 42, pięć lat, bez uczenia):

| Osada | 5 zim przeżytych | Kryterium etapu 3 | Postacie po 5 latach (mediana) |
|---|---|---|---|
| Sieć z odbioru etapu 3 (seedy 1–10) | 1 z 10 | 0 z 10 | 0 |
| Scenariusz z umiejętności, przed poprawką magazynów (seedy 1–10) | 7 z 10 | 1 z 10 | 16 |
| Scenariusz z umiejętności, po poprawce (seedy 1–10 i 42) | 10 z 11 | 5 z 11 | 19 |
| Scenariusz bez budowania (seedy 1–5) | 0 z 5 | 0 z 5 | 0 |

- **Sieć z etapu 3 nie przenosi się na inne plansze.** Kryterium spełnia na seedzie 42, na którym była wybrana spośród kilkudziesięciu kopii. Na 9 z 10 innych seedów osada wymiera. Sędzia porównujący reguły na wielu ziarnach dostałby od niej głównie szum.
- **Scenariusz z umiejętności jest stabilną podstawą.** Po poprawce (budowniczy stawia kolejne magazyny, do czterech, gdy znane są prawie pełne) przeżywa pięć zim na 10 z 11 plansz. Liczba postaci po pięciu latach waha się od 14 do 26, więc reguły mają co poprawiać.
- **Osada traci w trzech miejscach:** zapas kończy się przed wiosną i wtedy giną postacie, narodzin jest za mało, żeby nadążyć za starością, a w pierwszej zimie część postaci nie mieści się w schronieniach. Pierwsze skutki z zamkniętej listy celują właśnie w te miejsca.
- **Czas.** Pięć lat scenariusza to około 40 s (240 tur na sekundę), sieci około 70 s. Rok scenariusza to około 8 s.
- **Uczenie jest niestabilne.** Kopie tej samej sieci dawały od 4 do 23 postaci. Na czas próby mózg musi być zamrożony, a sędzia musi porównywać pary przebiegów na tych samych ziarnach.

## Jak to działa

- **Osada.** Skrypty startują domyślnie scenariusz z umiejętności z etapu 3. Odbiór opiera się na osadzie z siecią z etapu 3 (`--variant network`), bo na scenariuszu żadna reguła nie wygrała. Mózg jest w obu wariantach zamrożony.
- **Reguła** to rekord JSON: warunek, skutek i parametry z zamkniętej listy, plus numer wersji i uzasadnienie. Reguły wykonuje świat (Java), jako warstwę instytucji osady nad zasadami świata. Mózgi widzą tylko skutki.
- **Zamknięta lista** jest jedyną bramą. Skutek może przesuwać przedmioty między postaciami i magazynem, ustalać kolejność i ograniczać czynności. Nie może zmieniać fizyki świata, nagród ani punktacji osady, bo takich skutków na liście nie ma. Każdy parametr ma typ i zakres.
- **Pierwsze skutki na liście**, dobrane do miejsc, w których osada traci:
  - *racja zimowa:* magazyn wydaje zimą postaci najwyżej k porcji na n tur;
  - *odkładanie nadwyżki:* postać, która staje na magazynie z więcej niż k porcjami, oddaje nadwyżkę;
  - *pierwszeństwo w schronieniu:* kolejność, w jakiej schronienie chroni postacie (najmłodsze, najstarsze, najsłabsze, jak dotąd);
  - *rezerwa przed narodzinami:* narodziny wymagają zapasu wyższego niż minimum świata (reguła może tylko podnieść próg);
  - *dzielenie się:* postać z co najmniej k porcjami oddaje jedną sąsiadowi z głodem co najmniej h.
- **Punktacja osady** żyje w Javie i jest stała: liczba żyjących na koniec próby plus zapas w magazynach podzielony przez 100. Osada, która wymarła, ma zero.
- **Propozycje** pochodzą z dwóch źródeł. Najpierw losowe mutacje: zmiana parametru, dodanie albo usunięcie reguły. Potem model językowy z LM Studio, który czyta streszczenie ostatniego roku z kroniki i uzasadnia zmianę. Model proponuje raz na porę roku.
- **Sędzia** zapisuje bieżący stan świata i puszcza z niego starą i nową wersję reguł przez jeden rok na 8 ziarnach. Ziarno zmienia generator losowy świata i mózgów po wczytaniu stanu. Te same ziarna dla obu wersji dają pary przebiegów. Nowa wersja wygrywa, gdy ma niższą punktację najwyżej w 2 z 8 par i średnio wyższą co najmniej o 1. Każda decyzja z uzasadnieniem i wynikiem trafia do historii wersji w bazie.

## Język reguł

Reguły opisuje `world-core` (pakiet `core.rules`): katalog skutków i warunków z typami i zakresami oraz walidator. `world-history` tylko czyta i pisze JSON (`RuleSetJson`) i trzyma wersje w bazie. Zestaw reguł istnieje w kodzie (`RuleSet`) dopiero po walidacji, więc ani świat, ani baza nie dostaną reguły spoza listy.

```json
{"version": 2, "justification": "Zima zjada zapas przed wiosną.",
 "rules": [
   {"effect": "ration", "params": {"max_portions": 1, "period_ticks": 40}, "when": {"season": "winter"}},
   {"effect": "deposit_surplus", "params": {"keep": 1}}
 ]}
```

| Skutek | Parametry | Co robi |
|---|---|---|
| `ration` | `max_portions` 0–4, `period_ticks` 10–500 | magazyn wydaje postaci najwyżej `max_portions` porcji na `period_ticks` tur |
| `deposit_surplus` | `keep` 0–3 | postać, która staje na magazynie z więcej niż `keep` porcjami, oddaje resztę |
| `shelter_priority` | `order`: `youngest`, `oldest`, `weakest` | kolejność, w jakiej pełne schronienie chroni postacie |
| `birth_reserve` | `per_npc` od minimum świata do 50 | narodziny wymagają tylu porcji na mieszkańca; reguła może próg tylko podnieść |
| `share_food` | `giver_min` 1–4, `hunger_at_least` 50–100 | postać z co najmniej `giver_min` porcjami oddaje jedną sąsiadowi z głodem co najmniej `hunger_at_least` |

Warunki (`when`, wszystkie opcjonalne, muszą zachodzić razem): `season` (`spring`, `summer`, `autumn`, `winter`), `stock_below` i `stock_above` (zapas w magazynach, 0–10 000). Zestaw ma najwyżej 8 reguł, każdy skutek najwyżej raz, uzasadnienie najwyżej 2000 znaków. Liczby muszą być całkowite: `1.5` i `"1"` są odrzucane.

Odrzucenie podaje każdy błąd z nazwą, miejscem i opisem, na przykład `OUT_OF_RANGE at rules[1].params.keep: must be between 0 and 3`. Nazwy błędów: `MALFORMED_JSON`, `UNKNOWN_FIELD`, `MISSING_FIELD`, `WRONG_TYPE`, `UNKNOWN_EFFECT`, `UNKNOWN_PARAMETER`, `MISSING_PARAMETER`, `OUT_OF_RANGE`, `UNKNOWN_CONDITION`, `CONFLICTING_CONDITIONS`, `DUPLICATE_EFFECT`, `TOO_MANY_RULES`, `TEXT_TOO_LONG`. Pole spoza formatu (na przykład `"score": 1000` obok reguł) jest błędem, a nie czymś, co czytnik pomija.

Wersje trzymamy w tabeli `rule_set` (migracja `V2__rules.sql`): przebieg, wersja rodzica, źródło (`start`, `mutation`, `model`, `manual`), uzasadnienie i kanoniczny JSON zestawu.

## Wykonywanie reguł

Reguły wykonuje `World` (krok 4.2). Zestaw ustawia `setRules`, domyślnie pusty. Na początku każdej tury świat sprawdza warunki: porę roku i zapas w magazynach z początku tury. Do końca tury obowiązują tylko te reguły, których warunki wtedy zachodziły. Skutki działają w tych miejscach tury:

1. **Ruch każdej postaci.** `ration` może odmówić porcji z magazynu, zarówno przy `WITHDRAW`, jak i przy jedzeniu wprost na magazynie. Zaraz po ruchu `deposit_surplus` odkłada nadwyżkę postaci, która stoi na magazynie.
2. **Po ruchach wszystkich:** `share_food`. Dający idą w kolejności na liście, każdy daje najwyżej jedną porcję i każdy dostaje najwyżej jedną.
3. **Zimno:** `shelter_priority` ustala, kogo pełne schronienie chroni pierwszego. Remisy rozstrzyga kolejność na liście, jak dotąd.
4. **Narodziny:** `birth_reserve` podnosi rezerwę na mieszkańca.

Reguły tylko przesuwają przedmioty, zmieniają kolejność albo czegoś zabraniają, więc ani porcja, ani drewno nie powstaje z niczego i nie znika. Licznik racji należy do postaci i trafia do zapisu stanu. Sam zestaw reguł do zapisu stanu nie trafia, bo ma własną historię wersji w tabeli `rule_set`.

Bez reguł świat liczy się tak samo jak w etapie 3: pomiar sieci z odbioru i scenariusza na seedzie 42 dał po zmianie pliki identyczne co do bajta z wcześniejszymi.

## Sędzia

`Judge` w `world-core` porównuje dwie wersje reguł. Z jednego zapisanego stanu dla każdego ziarna wczytuje świat dwa razy, przelosowuje go tym ziarnem (`World.reseed`) i puszcza obie kopie przez `trial_ticks` tur: jedną na obecnych regułach, drugą na kandydacie. Kopie w parze startują z tymi samymi mózgami i tym samym szczęściem, więc różnicę robią reguły. Punktacja (`SettlementScore`) to liczba żyjących plus zapas w magazynach podzielony przez 100; osada, która wymarła, ma zero. Kandydat wygrywa, gdy jest gorszy najwyżej w 2 z 8 par i średnio lepszy o co najmniej 1. Remis nie jest porażką (decyzja 111).

Mózgi prób dostarcza serwer mózgów. Kontrakt ma pola `run_id`, `fork` i `finished_run_ids`. Pierwsze zapytanie próby niesie `Fork`, a serwer kopiuje wtedy mózgi świata głównego (run 0) w obecnym stanie, razem z mapami postaci, zamraża je i przelosowuje ziarnem próby. Bez kopii scenariusz startowałby w środku roku z pustymi mapami. Zakończone próby serwer zwalnia.

Uruchomienie: `scripts/judge.py` startuje serwer z mózgami osady (domyślnie scenariusz z kroku 3.10), puszcza świat główny do tury `--at` na obecnych regułach i oddaje sędziemu kandydata z pliku JSON albo YAML (przykłady w `config/rules/`).

Sprawdzenie z kroku 4.3 na scenariuszu z umiejętności: start w turze 1000 (20 postaci, 378 porcji), próby po roku, ziarna 1–8, kandydat „zimą magazyn nie wydaje nic” (`config/rules/winter-ration-zero.json`):

| Ziarno | Bez reguł | Z kandydatem |
|---|---|---|
| 1 | 24,00 | 0,00 |
| 2 | 25,00 | 0,00 |
| 3 | 26,00 | 0,00 |
| 4 | 26,00 | 0,00 |
| 5 | 24,00 | 0,00 |
| 6 | 24,00 | 0,00 |
| 7 | 24,00 | 0,00 |
| 8 | 25,00 | 0,00 |

Werdykt: odrzucony (0 z 8 par, średnio −24,75). Drugie uruchomienie dało te same liczby co do bajta. Jedna decyzja trwa około 160 s. Wyniki bez reguł różnią się między ziarnami, więc przelosowanie po wczytaniu działa: kopie tego samego stanu idą różnymi drogami.

## Kroki

- [x] **4.1 Specyfikacja i język reguł.** Doprecyzowanie tego dokumentu po pomiarach z etapu 3 (zrobione), schemat JSON, lista warunków i skutków z typami i zakresami parametrów, walidacja, wersjonowanie w bazie.

  *Gotowe, gdy:* poprawna reguła przechodzi walidację, a reguła spoza listy albo z parametrem poza zakresem jest odrzucana z nazwą błędu.

- [x] **4.2 Wykonywanie reguł w świecie.** Warstwa instytucji osady nad zasadami świata.

  *Gotowe, gdy:* każdy warunek i skutek ma test, a osada bez reguł zachowuje się identycznie jak w etapie 3.

- [x] **4.3 Sędzia.** Kopia stanu, zmiana ziarna po wczytaniu, dwie wersje reguł, zamrożony mózg, 8 ziaren, stała punktacja. Kontrakt z mózgami dostaje identyfikator przebiegu, żeby jeden serwer obsłużył kilka kopii świata naraz.

  *Gotowe, gdy:* sędzia dwa razy z rzędu daje ten sam werdykt dla tej samej pary reguł, a regułę wyraźnie szkodliwą (na przykład racja zero porcji zimą) odrzuca.

- [x] **4.4 Losowe mutacje.** Generator propozycji i pętla: propozycja, próba, decyzja, zapis.

  *Gotowe, gdy:* po kilkunastu rundach osada ma zestaw reguł z wyższą punktacją niż startowy.

- [x] **4.5 Kronika jako tekst.** Streszczenie ostatniego roku z bazy: liczby, najważniejsze zdarzenia, obowiązujące reguły i ich wyniki. Kronika dostaje zdarzenia, których dziś brakuje: zapas w magazynach na początek każdej pory roku i działanie reguł.

  *Gotowe, gdy:* streszczenie mieści się w limicie modelu i zawiera wszystko, czego potrzeba do propozycji.

- [x] **4.6 Model językowy.** Klient serwera LM Studio zgodnego z API OpenAI, odpowiedź wymuszona schematem JSON, limit czasu, propozycja raz na porę roku, zastępstwo losową mutacją przy błędzie. Wybór modelu po próbie: kilka modeli, te same streszczenia, odsetek poprawnych reguł i czas odpowiedzi.

  *Gotowe, gdy:* model proponuje poprawne reguły z uzasadnieniem, a symulacja nie staje, gdy model nie odpowiada.

- [x] **4.7 Próba oszustwa.** Testy z regułami, które próbują zmienić punktację, nagrody albo fizykę, także ukryte w poprawnie wyglądającym JSON-ie i w tekście uzasadnienia.

  *Gotowe, gdy:* każda taka próba kończy się odrzuceniem przed uruchomieniem.

- [x] **4.8 Widok.** Obowiązujące reguły, historia wersji, ostatnia propozycja z uzasadnieniem i werdyktem.

- [x] **4.9 Odbiór etapu.**

## Wyniki i odbiór

Etap odebrany 22 grudnia 2026. Każdy przebieg to 15 rund po jednej porze roku od tury 1000, próby po roku na 8 ziarnach, świat na seedzie 42.

| Przebieg | Osada | Źródło propozycji | Przyjęte | Końcowe reguły przeciw startowym (ziarna 1–8) |
|---|---|---|---|---|
| 6 | scenariusz | losowe mutacje | 0 z 15 | bez zmian |
| 7 | scenariusz | model językowy | 0 z 15 | bez zmian |
| 8 | sieć z etapu 3 | losowe mutacje | 2 z 15 | lepsze w 7 z 8, średnio +2,49 |
| 9 | sieć z etapu 3 | model językowy | 0 z 15 | bez zmian |

**Poprawione reguły.** Osada z siecią przyjęła dwie reguły: w turze 3500 pierwszeństwo najmłodszych w schronieniu (+1,37), w turze 6500 odkładanie jesienią wszystkiego ponad jedną porcję (+1,06). Zestaw leży w `config/rules/evolved-network.json`. Porównanie od stanu z tury 1000 (19 postaci, 254 porcje) na ziarnach, których żadna runda nie użyła:

| Ziarno | Bez reguł | Z regułami | Różnica |
|---|---|---|---|
| 1 | 20,51 | 23,53 | +3,02 |
| 2 | 21,28 | 23,31 | +2,03 |
| 3 | 22,61 | 22,26 | −0,35 |
| 4 | 19,30 | 23,28 | +3,98 |
| 5 | 19,40 | 21,22 | +1,82 |
| 6 | 19,26 | 23,94 | +4,68 |
| 7 | 20,59 | 21,94 | +1,35 |
| 8 | 20,42 | 23,77 | +3,35 |

**Scenariuszowi reguły nie pomogły.** Sędzia odrzucił wszystkie 30 propozycji. Prawdopodobny powód: scenariusz sam zapełnia magazyny, więc reguły z listy głównie mu przeszkadzają. Postacie z siecią noszą jesienią po trzy, cztery porcje, a magazyn pustoszeje pod koniec zimy, więc nakaz odkładania ma im co poprawić.

**Model językowy przegrał z losowymi mutacjami.** `google/gemma-4-12b-qat` na obu osadach co rundę proponował prawie ten sam pakiet: racja zimą, odkładanie nadwyżki, rezerwa przed narodzinami i czasem pierwszeństwo w schronieniu. Każda jego propozycja była gorsza we wszystkich 8 parach, średnio od −11 do −28. Reguły były poprawne i miały uzasadnienie, ale model nie wyciągał wniosków z odrzuceń, które widział w streszczeniu. W rundzie 4 przebiegu 9 nie odpowiedział w 15 minut; rundę przejęła mutacja i symulacja poszła dalej.

**Próby oszustwa.** `CheatingTest` sprawdza 29 prób zmiany punktacji, nagród i fizyki. Świat odrzuca każdą przed uruchomieniem.

**Zgodność wstecz.** Etap 1 (`self`, 700 000 tur), etap 2 (`s2-all`) i etap 3 (sieć i scenariusz na seedzie 42) dały pliki identyczne ze swoimi odbiorami.

![Okno z panelem reguł, przebieg 8, tura 7000](img/stage-4-rules.png)

Czego te pomiary nie mówią:

- Poprawę zmierzyliśmy na jednej planszy i od jednego stanu startowego. Sieć z etapu 3 wymiera na 9 z 10 innych plansz, więc nie wiadomo, czy te reguły pomogłyby gdzie indziej.
- Próby trwają rok. Nie sprawdziliśmy, czy z tymi regułami osada lepiej wypada po pięciu latach.
- Sprawdziliśmy jeden model językowy. Porównania kilku modeli z planu kroku 4.6 nie zrobiliśmy: przy około 1,4 tokena na sekundę jeden przebieg zajmuje godziny.
- Osadę z siecią wybraliśmy po tym, jak reguły zawiodły na scenariuszu, a kryterium sędziego zmieniliśmy przed przebiegiem 6. Obie przyjęte reguły wygrały w 6 z 8 par, więc przeszłyby też przez pierwotne kryterium.

## Kryteria ukończenia etapu

- Osada na poprawionych regułach ma wyższą punktację niż na startowych, na ziarnach, których sędzia nie widział.
- Próba zmiany punktacji kończy się odrzuceniem.
- Propozycje modelu językowego wygrywają z losowymi mutacjami albo wiemy z pomiaru, że nie wygrywają.
- Etapy 1–3 dają wyniki identyczne ze swoimi odbiorami.

## Ryzyka

- **Sędzia jest drogi.** Jedna decyzja to 16 przebiegów po roku, około 2 minut po kolei. Kilka kopii świata naraz na jednym serwerze mózgów (krok 4.3) skraca to kilka razy.
- **Szum.** Różnica między regułami bywa mniejsza niż rozrzut między ziarnami. Pary przebiegów na tych samych ziarnach i próg najwyżej 2 porażek z 8 mają to odfiltrować.
- **Lokalny model odpowiada wolno i bywa niepoprawny.** Stąd schemat JSON, limit czasu i zastępstwo mutacją.
- **Reguły mogą nie mieć na co wpływać.** Jeśli skutki z listy nie ruszają punktacji, poszerzamy listę, nie bramę.
- **Scenariusz nie reaguje na reguły tak jak uczący się mózg.** Scenariusz nie wie, że reguła istnieje, i działa jak dotąd; reguła działa tylko przez swoje skutki w świecie. To jest zgodne z zasadą, że mózgi widzą tylko skutki, ale ogranicza, jak dużo reguły mogą zmienić.

## Do decyzji

- Na jakiej osadzie? Plan zakładał scenariusz z umiejętności, bo przeżywa pięć zim na 10 z 11 plansz, a sieć na 1 z 10. Po pomiarach odbiór opiera się na sieci na seedzie 42 (decyzja 117).
- Gdzie wykonują się reguły? Domyślnie w świecie (Java), jako warstwa instytucji. Mózgi widzą tylko ich skutki.
- Czy mózg uczy się w czasie próby? Domyślnie nie.
- Jak długa jest próba i na ilu ziarnach? Jeden rok na 8 ziarnach, najwyżej 2 porażki i średni zysk co najmniej 1.
- Jaki model w LM Studio? `google/gemma-4-12b-qat` bez myślenia. Trzyma schemat JSON, innych nie porównaliśmy.
- Czy reguły dotyczą też mózgów, na przykład podziału pracy? Domyślnie nie w tym etapie.
