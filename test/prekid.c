// float u glavnom programu i u prekidima razlicitog prioriteta. Rezultat ne sme da zavisi od trenutka prekida.
#include <stdint.h>
#define R32(a) (*(volatile uint32_t *)(a))
struct { volatile uint32_t gotovo, tik, spoljni, unutrasnji, dubina, najdublje, redosled; volatile float glavni, tikova, spoljna, unutrasnja; volatile uint32_t bez, greska; } izlaz __attribute__((section(".izlaz")));
static float racun(float x, int n) { for (int i = 1; i <= n; i++) x = __builtin_sqrtf(x * 1.0001f + 1.0f / i) + 0.3f * x - x / 7.0f; return x; }
static void ulaz(void) { if (++izlaz.dubina > izlaz.najdublje) izlaz.najdublje = izlaz.dubina; }
void tik(void) { if (izlaz.tik < 300) { izlaz.tikova += 0.1f * izlaz.tik; izlaz.tik++; } else R32(0xE000E010) = 0; }
void unutrasnji(void) { ulaz(); izlaz.unutrasnji++; izlaz.unutrasnja = izlaz.unutrasnja * 0.5f + 1.25f; izlaz.redosled = izlaz.redosled * 31 + 2; izlaz.dubina--; }
void spoljni(void) {
    ulaz(); float a = izlaz.spoljna * 0.75f; izlaz.redosled = izlaz.redosled * 31 + 1;
    R32(0xE000E200) = 1 << 29; __asm volatile("dsb\nisb");          // vazniji prekid upada usred ovog
    izlaz.spoljna = a + 2.0f; izlaz.spoljni++; izlaz.redosled = izlaz.redosled * 31 + 3; izlaz.dubina--;
}
void start(void) {
    R32(0xE000ED88) |= 0xF << 20; __asm volatile("dsb\nisb");
    for (volatile uint32_t *p = (void *)&izlaz; p < (volatile uint32_t *)(&izlaz + 1); p++) *p = 0;
    float bez = 0; for (int k = 0; k < 40; k++) bez += racun(k, 50);
    R32(0xE000ED0C) = 0x05FA0300; *(volatile uint8_t *)0xE000E41C = 0x40; *(volatile uint8_t *)0xE000E41D = 0x20; *(volatile uint8_t *)0xE000ED23 = 0xF0;
    R32(0xE000E100) = 1 << 28 | 1 << 29;
    R32(0xE000E014) = 997; R32(0xE000E018) = 0; R32(0xE000E010) = 7;
    float sa = 0;
    for (int k = 0; k < 40; k++) { sa += racun(k, 50); R32(0xE000E200) = 1 << 28; __asm volatile("dsb\nisb"); }
    __asm volatile("cpsid i"); R32(0xE000E200) = 1 << 28; __asm volatile("dsb\nisb"); uint32_t pre = izlaz.spoljni; izlaz.greska = pre != 40; __asm volatile("cpsie i\nisb");
    while (izlaz.tik < 300) ;
    izlaz.glavni = sa; izlaz.bez = *(uint32_t *)&bez; izlaz.greska |= (bez != sa) << 1; izlaz.gotovo = 1;
    for (;;) ;
}
__attribute__((section(".v"), used)) void *const v[16 + 30] = {[0] = (void *)0x20018000, [1] = start, [15] = tik, [16 + 28] = spoljni, [16 + 29] = unutrasnji};
