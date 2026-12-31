# Nucleo kartica

**Vežbaj STM32 zadatke i kad nemaš ploču kod sebe.**

Dodatak za STM32CubeIDE koji pored koda prikazuje Nucleo F401RE sa ispitnim shieldom: tri diode, taster i enkoder. Pokreće tvoj prevedeni program, isti onaj koji bi išao na pravu ploču, bez ijedne izmene u kodu.

[![Preuzmi](https://img.shields.io/github/v/release/itzpere/nucleo-kartica?label=preuzmi&color=0b7a4b)](https://github.com/itzpere/nucleo-kartica/releases/latest)
[![Licenca: MIT](https://img.shields.io/badge/licenca-MIT-blue)](LICENSE)
![CubeIDE 1.2.0](https://img.shields.io/badge/STM32CubeIDE-1.2.0-03234b)

![Program radi u Debug-u: levo kod, desno ploča i vrednosti promenljivih](slike/debug.png)

## Šta dobijaš

- **Ploča pored koda.** Klikneš zeleni shield i program radi. Taster i enkoder pokrećeš mišem ili tastaturom.
- **Pravi Debug.** Breakpoint, korak po korak i Live Expressions, u istim prozorima kao sa pravom pločom.
- **Objašnjenje kad ne radi.** Klik na diodu pokaže šta nije podešeno, a pad programa kaže razlog i red u kodu.
- **Grafik signala.** Vidiš PWM periodu, trajanje i učestanost, bez osciloskopa.
- **Ništa dodatno.** Jedan zip, bez posebne Jave, naloga i interneta.

## Instalacija

1. Preuzmi `nucleo-kartica.zip` iz [poslednjeg izdanja](https://github.com/itzpere/nucleo-kartica/releases/latest). Ne raspakuj ga.
2. U CubeIDE-u otvori **Help > Install New Software > Add > Archive** i izaberi zip.
3. Štikliraj **Nucleo kartica**, pa **Next, Next, Finish**. Na pitanje o nepotpisanom sadržaju izaberi **Install anyway**, pa **Restart Now**.

Isti zip je za Linux i Windows. Na Windowsu još nije isprobano, pa javi ako nešto zapne.

Zatim otvori `main.c` i klikni **zeleni shield** u traci sa alatkama. Za Debug klikni **shield sa bubicom**.

| Na ploči | Mišem | Tastaturom (prvo klikni ploču) |
|---|---|---|
| Okreni enkoder | točkić iznad ploče, ili ◀ ▶ | strelice |
| Pritisni SW1 | klik na enkoder, ili dugme SW1 | razmak |
| Zašto dioda ne radi? | klik na diodu | |

## Kako pomaže u učenju

### Zašto dioda ne svetli?

Klikni je. Kartica redom proveri takt, podešavanje pina i ono što program trenutno radi, pa označi odakle da kreneš.

![Prozor sa proverama za zelenu diodu](slike/zasto.png)

### Program se srušio

Umesto da samo stane, kartica napiše šta se desilo i u kom redu. Klik na taj red otvara ga u editoru.

<img src="slike/greska.png" width="440" alt="Poruka da program upisuje van niza, sa imenom funkcije i brojem reda">

### Da li je PWM dobro podešen?

Tab **Grafik** pokazuje dve periode na svakoj diodi, sa procentom i učestanošću. Ovde usput i upozorava da je takt ostao na 16 MHz.

<img src="slike/pwm.png" width="440" alt="Grafik PWM signala za tri diode">

### Koliko je sada promenljiva?

Tab **Promenljive** prikazuje globalne i static promenljive dok program radi, i bez Debug-a.

<img src="slike/promenljive.png" width="440" alt="Tabela promenljivih sa vrednostima">

## Šta radi, a šta ne

| Radi | Ne radi |
|---|---|
| GPIO i spoljni prekidi (EXTI) | ADC |
| Tajmeri, prekidi tajmera, PWM, enkoder | DMA |
| UART, sa terminalom u kartici | SPI i I2C |
| Takt (RCC), SysTick, FPU | Upis u flash iz programa |
| Poskakivanje tastera, za vežbanje debounce-a | Druge ploče osim F401RE |

Ako program koristi ADC, DMA, SPI ili I2C, kartica to i napiše.

## Koliko se slaže sa pravom pločom

- **Čip je poređen sa pravim Nucleo F401RE.** Svih 26 izmerenih vrednosti se poklapa, a isti nasumični scenariji tajmera, ulaza i prekida puštani su i na ploči i u kartici.
- **Poznate razlike:** prazna petlja je oko 9 % sporija nego na ploči. U manje od 1 % nasumičnih scenarija razlikuje se trenutak nekog događaja.
- **Još nije isprobano:** Windows, iako je pravljena i za njega, i poređenje sa pravim shieldom.

## Kako radi

```mermaid
flowchart LR
    A[main.c] -->|CubeIDE prevede| B[program .elf]
    B --> C[Simulator čipa F401]
    C <-->|pinovi| D[Shield: diode, SW1, enkoder]
    D <--> E[Kartica pored koda]
    C <-->|GDB| F[Debug i Live Expressions]
```

Simulator izvršava iste mašinske instrukcije kao čip. Zato rade HAL i kod koji CubeMX napravi, a ne samo posebno pripremljeni primeri.

## Česta pitanja

**Da li moram da menjam projekat?** Ne. Isti projekat posle ide na pravu ploču.

**Zašto ne radi obično dugme Debug?** Ono traži pravu ploču. Za karticu koristi shield sa bubicom.

**Kako da je uklonim?** **Help > About > Installation Details > Nucleo kartica > Uninstall**.

## Greške i predlozi

Otvori [Issue](https://github.com/itzpere/nucleo-kartica/issues) i napiši šta je trebalo da se desi, a šta se desilo. Najviše pomaže kad dodaš sliku kartice i `.elf` iz foldera `Debug`.

Ako hoćeš da menjaš kod, kreni od [RAZVOJ.md](RAZVOJ.md).

## Licenca

[MIT](LICENSE). Tuđi delovi zadržavaju svoje licence: `lib-win/` je Eclipse SWT (Eclipse Public License 1.0), `lib-linux/` je ncurses ([licenca](lib-linux/LICENCA-ncurses.txt)), a programi u `test/elf/` sadrže i ST-ov HAL (BSD 3-Clause).

Projekat nije povezan sa kompanijom STMicroelectronics.
