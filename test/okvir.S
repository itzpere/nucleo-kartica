@ Za svaki zapis: ucitaj APSR i r0-r11, izvrsi probni kod, snimi registre, APSR i radnu memoriju.
@ Stane u 96 KB prave ploce: ceka da se u 0x20017F00 upise kraj, pa u 0x20017F04 pocetak zapisa; na kraju to vrati na 0.
@ Zapis (136 B): kod 20 B, APSR, r0-r11, s0-s15. Rezultat (184 B): APSR, r0-r11, 16 reci memorije, s0-s15, FPSCR.
.syntax unified
.cpu cortex-m4
.thumb
.fpu fpv4-sp-d16
.word 0x20017E00, start+1, stop+1, stop+1
.thumb_func
start:  ldr r0, =0xE000ED88
        ldr r1, =0xF00000
        str r1, [r0]
        dsb
        isb
        ldr r0, =0x20017F04
        movs r1, #0
        str r1, [r0]
cekaj:  ldr r0, =0x20017F04
        ldr r12, [r0]
        cmp r12, #0
        beq cekaj
        ldr r11, =0x20000000
        push {r11}
petlja: ldr r1, =0x20014000
        ldr r2, =0x9E3779B9
        movs r3, #16
1:      str r2, [r1], #4
        add r2, r2, r2, lsl #3
        subs r3, #1
        bne 1b
        add.w r0, r12, #72
        vldmia r0, {s0-s15}
        movs r0, #0
        vmsr fpscr, r0
        ldr r0, [r12, #20]
        msr apsr_nzcvqg, r0
        add.w r0, r12, #24
        ldm.w r0, {r0-r11}
        orr.w r12, r12, #1
        blx r12
        push {r0-r11}
        mrs r0, apsr
        push {r0}
        ldr r1, [sp, #52]
        mov r2, sp
        movs r3, #13
1:      ldr r4, [r2], #4
        str r4, [r1], #4
        subs r3, #1
        bne 1b
        ldr r2, =0x20014000
        movs r3, #16
1:      ldr r4, [r2], #4
        str r4, [r1], #4
        subs r3, #1
        bne 1b
        vstmia r1!, {s0-s15}
        vmrs r4, fpscr
        str r4, [r1], #4
        add sp, #56
        push {r1}
        bic.w r12, r12, #1
        add.w r12, r12, #136
        ldr r0, =0x20017F00
        ldr r1, [r0]
        cmp r12, r1
        bne petlja
        pop {r11}
        movs r1, #0
        str r1, [r0, #4]
        b cekaj
.thumb_func
stop:   b stop
.ltorg
.align 2
zapisi:
