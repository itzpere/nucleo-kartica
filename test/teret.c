#include <stdint.h>
extern uint32_t _estack; void start(void);
__attribute__((section(".v"), used)) void *const v[] = {(void *)0x20018000, start};
static uint32_t a[512]; volatile uint32_t krugova, crc;
void start(void) {
    uint32_t x = 1, sum = 0;
    for (;;) {
        for (int i = 0; i < 512; i++) { x = x * 1664525u + 1013904223u; a[i] = x; }
        for (int g = 256; g; g /= 2) for (int i = g; i < 512; i++) { uint32_t t = a[i]; int j = i; for (; j >= g && a[j - g] > t; j -= g) a[j] = a[j - g]; a[j] = t; }
        uint8_t *b = (uint8_t *)a;
        for (int i = 0; i < 2048; i++) { sum ^= b[i]; for (int k = 0; k < 8; k++) sum = sum >> 1 ^ (0xEDB88320u & -(sum & 1)); }
        crc = sum / (x % 97 + 1); krugova++;
    }
}
