// Prekidi: (1) TIM2 ciji handler ne obrise UIF mora stalno da se ponavlja, (2) TIM3 koji obrise tacno jednom po periodi, (3) UART vraca slovo, (4) NVIC_SystemReset.
#include <stdint.h>
#define R32(a) (*(volatile uint32_t *)(a))
struct { volatile uint32_t lud, uredan, slova, start; } izlaz __attribute__((section(".izlaz")));
void lud(void) { if (++izlaz.lud == 1000) R32(0xE000E180) = 1 << 28; }
void uredan(void) { R32(0x40000410) = 0; izlaz.uredan++; if (izlaz.uredan == 5) { R32(0x4000000C) = 1; R32(0x40000000) = 1; } }
void slovo(void) { R32(0x40004404) = R32(0x40004404) + 1; izlaz.slova++; }
void start(void) {
    izlaz.start = R32(0x40023874) >> 24; izlaz.lud = izlaz.uredan = izlaz.slova = 0;
    R32(0x40023830) = 3; R32(0x40023840) = 0x20003; __asm volatile("dsb");
    R32(0x40020020) = 0x7700; R32(0x40020000) |= 0xA0; R32(0x40004408) = 139; R32(0x4000440C) = 0x202C;
    R32(0x40000028) = 15; R32(0x4000002C) = 99; R32(0x40000428) = 15; R32(0x4000042C) = 999; R32(0x40000414) = 1; R32(0x40000410) = 0;
    R32(0xE000E100) = 1 << 28 | 1 << 29; R32(0xE000E104) = 1 << 6; R32(0x4000040C) = 1; R32(0x40000400) = 1;
    while (izlaz.slova < 3) __asm volatile("wfi");
    while (!(R32(0x40004400) & 0x40)) ;
    if (izlaz.start != 0x14) R32(0xE000ED0C) = 0x05FA0004;
    for (;;) ;
}
__attribute__((section(".v"), used)) void *const v[16 + 40] = {[0] = (void *)0x20018000, [1] = start, [16 + 28] = lud, [16 + 29] = uredan, [16 + 38] = slovo};
