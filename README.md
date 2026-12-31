# Nucleo simulator u Javi (u izradi)

Zamena za dodatak sa Renode-om: mali simulator STM32F401 unutar CubeIDE 1.2.0, za Windows i Linux.
Koristi se samo ovaj. Stari dodatak (`nucleo.simulator_1.1.0`) treba jos jedino zbog Renode-a u njemu: ako ga uklonis, `sve.sh` preskace poredjenje sa Renode-om.

## Pravila

- **Windows je uslov, ne dodatak.** Samo Java 8 i ono sto CubeIDE vec nosi. Bez skripti, native biblioteka, pregledaca i spoljnih programa u radu. `lib-win/` sadrzi SWT iz Windows CubeIDE-a, da se kartica prevede i prema njemu.
- **Cip ne zna za CubeIDE.** `src/cip` nema Eclipse, niti, ni pravo vreme: dobija broj taktova i izvrsava ih.
- Mreza samo na `127.0.0.1` (GDB), da Windows Firewall ne pita nista.
- `Cpu.inner` mora ispod 8000 bajtova bajtkoda, inace ga Java ne prevodi u masinski kod.

## Koraci

1. [x] Procesor bez FPU i brzina
2. [x] FPU i prekidi uporedjeni sa Renode-om
   [x] Pad programa: poruka studentu sta je pogresio i u kom redu
3. [x] Tajmeri, pinovi, enkoder, UART; preskakanje praznog cekanja; `Test1`, `test2`, `test3`
4. [x] Kartica sa shieldom (USB gore)
   [x] Grafik signala i promenljive
5. [x] Debug i breakpoint
6. [x] Jedan paket za Windows i Linux
7. [x] Poredjenje sa pravom plocom (Nucleo bez shielda)
8. [ ] Proba na pravom Windowsu

## Provere

**Sve odjednom: `test/sve.sh`**, a sa pravom plocom bez shielda `NUCLEO_SN=... test/sve.sh ploca` (brise program na ploci; sacuvaj ga pre toga).

Sta je pokazala prava ploca:
- Renode je dobar sudija za obicne instrukcije. Gresi kod STM sa bazom u spisku i GE bitova (USAX, USUB16); tu smo mi isti kao ploca.
- Renode nije dobar sudija za trajanje petlji i za periferije. Zato `Provera.java` poredi sa brojevima izmerenim na ploci, a `skripta.py` pusta nasumicne scenarije tajmera, ulaza i EXTI-ja i kod nas i na ploci.
- Poznate razlike: prazna petlja je kod nas oko 9 % sporija; retko (ispod 1 % scenarija) razlika kad upis u tajmer padne tacno na otkucaj ili kod SWIER-a. `skripta.py` zato pada tek preko 2 %.

Prevodjenje: `./build.sh` (sam udje u distrobox ako nema javac)

Paket: `./paket.sh` prevede i napravi `nucleo-kartica.zip`, isti za Windows i Linux. `build.sh` prevodi i prema Windows SWT-u.
Proba u CubeIDE-u ide na kopiji IDE-a (`cp -a --reflink`), nikad na pravom.

- `test/uporedi.py <folder> <seme> <broj> [fpu]`: nasumicne instrukcije, mi protiv Renode-a. Izuzeto, jer Renode odstupa od ARM uputstva:
  STM sa bazom u spisku, UHADD8/UHSUB8, GE bitovi posle ASX, SAX i USUB16. Od FPSCR porede se samo N, Z, C i V.
- `test/prekid.c` (+ `prekid.ld`): float u glavnom programu, SysTick-u i dva ugnjezdena prekida; `Slika.java` izbaci RAM, isti kao u Renode-u.
- FPU ne podrzava: flush-to-zero, default-NaN, drugacije zaokruzivanje pri racunanju, zbirne zastavice gresaka. HAL ih ne ukljucuje.
- `test/projekti.py <folder> <elf>...`: isti klikovi u nas i u stari simulator, poredi LED diode, enkoder i promenljive svake ms.
- `test/Isto.java`: preskakanje cekanja ne menja nista, u takt.
- `test/Periferije.java [seme]`: brojevi iz RM0368 izracunati rucno, pa 20.000 nasumicnih scenarija (cesto pitan = retko pitan tajmer).
- `test/Prekidi.java` + `zaboravljeno.c`: neobrisana zastavica, UART prekid, softverski reset.
- `test/Ploca.java mh75.elf zaboravljeno.elf`: taster, enkoder i poskakivanje, UART, ponovno ucitavanje, losi fajlovi.
- `test/Prozor.java`: cela kartica u obicnom prozoru, snimi sliku.
- `test/Brzina.java`: koliko puta brze od ploce; sa `-Dsve=1` bez preskakanja.

- `test/greske.py <folder>`: 11 tipicnih gresaka iz `greske.c`, poruka i red moraju da se poklope.
- `test/debager.py <elf> <gdb skript> [sekundi]`: pravi ARM GDB na nasem serveru. `test/pauza.py <greska0.elf>`: pauza i nagli prekid veze.

## Debug

`ploca/Gdb` je GDB server na 127.0.0.1 i slucajnom portu. `dodatak/Debag` pokrece obican CDT-ov "GDB Hardware Debugging", ne ST-ov Debug:
ST-ov proverava da li je na vezi pravi ST cip, i to ne zaobilazimo.
`dodatak/Uzivo` daje podatke ST-ovom prozoru Live Expressions. Prozor u aktivnoj sesiji trazi javni servis `IGDBLiveDataService`, bez provere cipa.
Servis ima svoj GDB na drugom ulazu simulatora (`readerPort`), koji samo cita. Proba: `test/uzivo.py <mh75.elf>`.
GDB iz CubeIDE-a na novom Linuxu ne krece bez `libncurses.so.5`. Zato paket nosi `lib-linux/` (Ubuntu 22.04), a koristi ga samo ako GDB sam ne krene.

Projekat u folderu sa nasim slovima: CDT ne razume takvu putanju od GDB-a, pa je `Debag.plainPath` zameni obicnim imenom (`test/putanja.py`).

## Kako je podeljeno

`cip` je cip, `ploca` je shield i pravo vreme (nit), `prozor` je SWT crtez, `dodatak` je veza sa CubeIDE-om. Svaki sloj zna samo za one pre sebe.

`Mcu` je jedina klasa za spolja: `load`, `reset`, `run(nanosekunde)`, `drive(pin)`, `highTime(pin)` za jacinu LED, `send`/`serial`, `notes()`.
Unutra: `Cpu`, `Nvic`, `Fpu`, `Rcc`, `Gpio`, `Exti`, `Timer`, `Usart`. Periferija bez takta u RCC-u ne radi i upise poruku u `notes()`.

Nema: ADC, DMA, SPI, I2C, watchdog, RTC, upis u flash iz programa, veza tajmer-tajmer, ETR. Program koji ih koristi dobija poruku.

## Pravilo za commit

Jedini autor je vlasnik repoa. Claude i drugi alati ne upisuju se kao autor ni koautor. To cuva `.githooks/commit-msg`; posle kloniranja ga ukljuci sa `git config core.hooksPath .githooks`.

## Licenca

Kod je pod licencom [MIT](LICENSE). Tudji delovi zadrzavaju svoje: `lib-win/` je Eclipse SWT (Eclipse Public License 1.0), `lib-linux/` je ncurses ([licenca](lib-linux/LICENCA-ncurses.txt)), a programi u `test/elf/` sadrze i ST-ov HAL (BSD 3-Clause).
