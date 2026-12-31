// Tipicne greske, po jedna u programu (-DKOJA=n). Simulator mora da kaze sta je i u kom redu.
#include <stdint.h>
#include <stdbool.h>
#define R32(a) (*(volatile uint32_t *)(a))
typedef enum { CEKANJE, TREPERI, KRAJ = 7 } Stanje;
volatile Stanje stanje = TREPERI; volatile int8_t mali = -5; volatile uint16_t veliki = 65535; float broj = 1.5f; volatile bool pritisnut = true;
volatile int niz[4] = {1, -2, 3, 4}; char slovo = 'A'; const int stalno = 5; int64_t dugo = -7; void (*funkcija)(void);
volatile int nula, zastavica;
int brojac(void) { static int poziva = 41; return ++poziva; }
void Error_Handler(void) { }
void Default_Handler(void) { for (;;) ; }
void sat(void) {
    zastavica = 1;
#if KOJA == 7
    while (zastavica) ;
#endif
}
int dubina(int n) { volatile int x[50]; x[0] = n; return dubina(n + 1) + x[0]; }
void start(void) {
    extern uint32_t _d, _e, _l; for (uint32_t *p = &_d, *q = &_l; p < &_e; ) *p++ = *q++;
    brojac(); stanje = KRAJ;
    R32(0xE000E014) = 15999; R32(0xE000E010) = 7;
#if KOJA == 1
    funkcija();                                     // RED1
#elif KOJA == 2
    niz[100000] = 1;                                // RED2
#elif KOJA == 3
    volatile int *p = 0; *p = 3;                    // RED3
#elif KOJA == 4
    *(volatile int *)&stalno = 6;                   // RED4
#elif KOJA == 5
    nula = 10 / nula;                               // RED5
#elif KOJA == 6
    R32(0x40023840) = 1; R32(0x4000002C) = 99; R32(0x4000000C) = 1; R32(0xE000E100) = 1 << 28; R32(0x40000000) = 1;
#elif KOJA == 8
    Error_Handler();                                // RED8
#elif KOJA == 9
    dubina(0);
#elif KOJA == 10
    nula = niz[0x20000000];                         // RED10
#endif
    zastavica = 0;
    while (!zastavica) ;                            // CEKANJE
    nula = 1;
    for (;;) ;
}
__attribute__((section(".v"), used)) void *const v[16 + 40] = {[0] = (void *)0x20018000, [1] = start, [15] = sat, [16 + 28] = Default_Handler};
