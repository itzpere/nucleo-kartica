tbreak main
continue
info registers xpsr sp
next
next
break taster_1ms
continue
bt
finish
delete
watch uSysTime
continue
continue
delete
break HAL_TIM_PeriodElapsedCallback
continue
bt
delete
info line
stepi
x/3i $pc
p uSysTime
set var uSysTime=5000
p uSysTime
p $s0
