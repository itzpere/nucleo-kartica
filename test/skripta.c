// Izvrsava spisak upisa i citanja registara iz flesa, isti na pravoj ploci i u simulatoru. Pravi ga skripta.py.
#include <stdint.h>
#define R32(a) (*(volatile uint32_t *)(a))
#define KRAJ R32(0x20017F00)
#define IDI R32(0x20017F04)
#define BROJ ((volatile uint32_t *)0x20017000)      // koliko puta je koji prekid pozvan
typedef struct { uint32_t a, v; } Op;               // a: 0 cekaj do takta v, 1 nov scenario, inace adresa (+1 cita, +2 upis 16 bita)
static void tim(uint32_t t) { uint32_t s = R32(t + 16) & R32(t + 12) & 0x5F; if (s) { R32(t + 16) = ~s; (void)R32(t + 16); } }
void prekid(void) {
    uint32_t n; __asm volatile("mrs %0, ipsr" : "=r"(n)); n -= 16; BROJ[n]++;
    if (n >= 24 && n <= 27) { tim(0x40010000); if (n < 27) tim(0x40014000 + (n - 24) * 0x400); }
    else if (n >= 28 && n <= 30) tim(0x40000000 + (n - 28) * 0x400);
    else if (n == 50) tim(0x40000C00);
    else { R32(0x40013C14) = n >= 6 && n <= 10 ? 1 << (n - 6) : n == 23 ? 0x3E0 : 0xFC00; (void)R32(0x40013C14); }
    __asm volatile("dsb");
}
static void nov(void) {
    for (int i = 0; i < 3; i++) R32(0xE000E180 + 4 * i) = ~0u;
    R32(0x40023830) = 7; R32(0x40023840) = 15; R32(0x40023844) = 1 | 1 << 14 | 7 << 16; (void)R32(0x40023844);
    R32(0x40023810) = 7; R32(0x40023820) = 15; R32(0x40023824) = 1 | 1 << 14 | 7 << 16; (void)R32(0x40023824);
    R32(0x40023810) = 0; R32(0x40023820) = 0; R32(0x40023824) = 0; (void)R32(0x40023824);
    for (int i = 0; i < 16; i += 4) R32(0x40013C00 + i) = 0;
    R32(0x40013C14) = 0x7FFFFF; (void)R32(0x40013C14); __asm volatile("dsb");
    for (int i = 0; i < 60; i++) BROJ[i] = 0;
    for (int i = 0; i < 3; i++) R32(0xE000E280 + 4 * i) = ~0u;
    R32(0xE000E100) = 0x1F << 6 | 1 << 23 | 0x7F << 24; R32(0xE000E104) = 1 << 8 | 1 << 18;
}
void start(void) {
    R32(0xE000E014) = 0xFFFFFF; R32(0xE000E018) = 0; R32(0xE000E010) = 5;      // SysTick meri vreme: DWT gasi CubeProgrammer kad se odspoji
    for (IDI = 0;; IDI = 0) {
        while (!IDI) ;
        uint32_t t0 = 0, *out = (uint32_t *)0x20000000;
        for (const Op *p = (const Op *)IDI, *e = (const Op *)KRAJ; p < e; p++) {
            uint32_t a = p->a, v = p->v;
            if (a == 0) while (((t0 - R32(0xE000E018)) & 0xFFFFFF) < v) ;
            else if (a == 1) { nov(); t0 = R32(0xE000E018); }
            else if (a & 1) *out++ = R32(a - 1);
            else if (a & 2) *(volatile uint16_t *)(a - 2) = v;
            else R32(a) = v;
        }
        for (int i = 0; i < 3; i++) R32(0xE000E180 + 4 * i) = ~0u;
    }
}
__attribute__((section(".v"), used)) void *const v[16 + 85] = {[0] = (void *)0x20017E00, [1] = start, [16 ... 16 + 84] = prekid};
