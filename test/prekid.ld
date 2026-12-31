SECTIONS { .v 0x08000000 : { *(.v) } .text : { *(.text*) *(.rodata*) } .izlaz 0x20000000 (NOLOAD) : { *(.izlaz) } .bss : { *(.bss*) } /DISCARD/ : { *(.ARM*) *(.comment) *(.note*) } }
