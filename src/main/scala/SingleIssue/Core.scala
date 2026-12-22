package SingleIssue

import chisel3._
import chisel3.util._
import _root_.Core.Constants._
import _root_.Core.Instructions._

class Core extends Module {
  val io = IO(new Bundle {
    val imem = Flipped(new IMemPortIO())
    val dmem = Flipped(new DMemPortIO())
  })

  /* 基础设施 */
  val pc_reg = RegInit(START_ADDR.pad(WORD_LEN))

  /* IF：取指 */
  pc_reg := pc_reg + 4.U(WORD_LEN.W)
  io.imem.addr := pc_reg >> 2
  val inst = io.imem.inst

  printf(p"pc_reg: 0x${Hexadecimal(pc_reg)}\n")
  printf(p"inst: 0x${Hexadecimal(inst)}\n")
  printf("-----------\n")

  /* ID：译码 */
  val regfile = Mem(32, UInt(WORD_LEN.W))
  val rs1_addr = inst(19, 15)
  val rs2_addr = inst(24, 20)
  val wb_addr = inst(11, 7)

  val rs1_data = Mux(rs1_addr =/= 0.U,
    regfile(rs1_addr), 0.U(WORD_LEN.W))
  val rs2_data = Mux(rs2_addr =/= 0.U,
    regfile(rs2_addr), 0.U(WORD_LEN.W))

  printf(p"rs1_addr: ${rs1_addr}\n")
  printf(p"rs1_data: 0x${Hexadecimal(rs1_data)}\n")
  printf(p"rs2_addr: ${rs2_addr}\n")
  printf(p"rs2_data: 0x${Hexadecimal(rs2_data)}\n")

  val imm_i = inst(31, 20)
  val imm_i_sext = Cat(Fill(20, imm_i(11)), imm_i)
  val imm_s = Cat(inst(31, 25), inst(11, 7))
  val imm_s_sext = Cat(Fill(20, imm_s(11)), imm_s)

  /* EXE：执行 */
  val alu_out = MuxCase(
    0.U(WORD_LEN.W),
    Seq(
      (inst === LW)   -> (rs1_data + imm_i_sext),
      (inst === SW)   -> (rs1_data + imm_s_sext),
      (inst === ADD)  -> (rs1_data + rs2_data),
      (inst === ADDI) -> (rs1_data + imm_i_sext),
      (inst === SUB)  -> (rs1_data - rs2_data),
      (inst === AND)  -> (rs1_data & rs2_data),
      (inst === OR)   -> (rs1_data | rs2_data),
      (inst === XOR)  -> (rs1_data ^ rs2_data),
      (inst === ANDI) -> (rs1_data & imm_i_sext),
      (inst === ORI)  -> (rs1_data | imm_i_sext),
      (inst === XORI) -> (rs1_data ^ imm_i_sext)
    )
  )

  /* MEM：访存 */
  io.dmem.addr := alu_out >> 2
  io.dmem.write_enable := (inst === SW)
  io.dmem.write_data := rs2_data

  /* WB：写回 */
  val wb_data = Mux(inst === LW, io.dmem.read_data, alu_out)

  val wb_enable = inst === LW || inst === ADD || inst === ADDI ||
    inst === SUB || inst === AND || inst === OR || inst === XOR ||
    inst === ANDI || inst === ORI || inst === XORI

  when(wb_enable && wb_addr =/= 0.U) {
    regfile(wb_addr) := wb_data
  }

  /* 调试打印 */
  printf(p"wb_addr: 0x${Hexadecimal(wb_addr)}\n")
  printf(p"alu_out: 0x${Hexadecimal(alu_out)}\n")
  printf(p"wb_data: 0x${Hexadecimal(wb_data)}\n")
  printf(p"dmem.addr: 0x${Hexadecimal(io.dmem.addr)}\n")
  printf(p"dmem.wen: 0x${Hexadecimal(io.dmem.write_enable)}\n")
  printf(p"dmem.wdata: 0x${Hexadecimal(io.dmem.write_data)}\n")

  /* 波形观察：保留实验相关寄存器的可见信号 */
  val debug_x0 = WireDefault(0.U(WORD_LEN.W))
  val debug_x5 = WireDefault(regfile(5.U))
  val debug_x6 = WireDefault(regfile(6.U))
  val debug_x7 = WireDefault(regfile(7.U))
  val debug_x10 = WireDefault(regfile(10.U))
  Seq(pc_reg, inst, rs1_addr, rs2_addr, wb_addr, rs1_data, rs2_data,
    imm_i_sext, imm_s_sext, alu_out, wb_data, wb_enable).foreach(d => dontTouch(d))
  dontTouch(debug_x0)
  dontTouch(debug_x5)
  dontTouch(debug_x6)
  dontTouch(debug_x7)
  dontTouch(debug_x10)
}
