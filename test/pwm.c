// PWM na sve tri LED: PA8 (TIM1 CH1) 25 % na 1 kHz, PA9 (TIM1 CH2) 60 %, PB10 (TIM2 CH3) 10 % na 50 Hz. Takt 16 MHz. Za Prozor (izbor "PWM perioda").
#define R(a) (*(volatile unsigned *)(a))
void start(void) {
	R(0x40023830) = 3; R(0x40023844) = 1; R(0x40023840) = 1;
	R(0x40020000) = 0xA80A0000; R(0x40020024) = 0x11; R(0x40020400) = 0x200280; R(0x40020424) = 0x100;
	R(0x40010028) = 15; R(0x4001002C) = 999; R(0x40010034) = 250; R(0x40010038) = 600; R(0x40010018) = 0x6060; R(0x40010020) = 0x11; R(0x40010044) = 0x8000; R(0x40010014) = 1; R(0x40010000) = 1;
	R(0x40000028) = 15; R(0x4000002C) = 19999; R(0x4000003C) = 2000; R(0x4000001C) = 0x60; R(0x40000020) = 0x100; R(0x40000014) = 1; R(0x40000000) = 1;
	for (;;);
}
__attribute__((section(".prvo"), used)) void *const vektori[] = {(void *)0x20018000, start};
