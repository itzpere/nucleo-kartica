SECTIONS { .v 0x08000000 : { *(.v) } .text : { *(.text*) *(.rodata*) } .data 0x20016000 (NOLOAD) : { *(.data*) *(.bss*) } /DISCARD/ : { *(.ARM*) *(.comment) *(.note*) } }
