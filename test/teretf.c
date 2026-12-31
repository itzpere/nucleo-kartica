// Teska proba za float: filter i rotacija, bez ikakvog cekanja.
#include <stdint.h>
void start(void);
__attribute__((section(".v"), used)) void *const v[] = {(void *)0x20018000, start};
static float a[256]; volatile float izlaz;
void start(void) {
    *(volatile uint32_t *)0xE000ED88 |= 0xF << 20; __asm volatile("dsb\nisb");
    float x = 1, y = 0, sum = 0;
    for (;;) {
        for (int i = 0; i < 256; i++) { float t = x * 0.9998f - y * 0.02f; y = y * 0.9998f + x * 0.02f; x = t; a[i] = x; }
        for (int i = 2; i < 256; i++) sum = sum * 0.95f + (a[i] + a[i - 1] * 0.5f - a[i - 2]) / 3.0f;
        izlaz = __builtin_sqrtf(sum * sum + 1.0f);
    }
}
