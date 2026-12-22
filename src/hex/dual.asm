addi a0, zero, 0x100
addi t0, zero, 10
sw t0, 0(a0)
addi t0, zero, 20
sw t0, 4(a0)
addi t0, zero, 0x123
sw t0, 8(a0)
addi t0, zero, 0x1f
sw t0, 12(a0)
lw t1, 0(a0)
lw t2, 4(a0)
lw t3, 8(a0)
lw t4, 12(a0)
or t5, t1, t2
add t5, t5, t3
andi t6, t4, 0xf
xor t0, t5, t6
nop
sw t0, 16(a0)
nop
