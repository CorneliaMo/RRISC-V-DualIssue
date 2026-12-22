package DualIssue

import chisel3._
import chisel3.util._
import _root_.Core.Instructions._

class Decoded extends Bundle {
  val inst = UInt(32.W)
  val rs1 = UInt(5.W)
  val rs2 = UInt(5.W)
  val rd = UInt(5.W)
  val imm = UInt(32.W)
  val load = Bool()
  val store = Bool()
  val uses1 = Bool()
  val uses2 = Bool()
  val writes = Bool()
}

class Frontend(program: Seq[BigInt]) extends Module {
  require(program.nonEmpty && program.forall(x => x >= 0 && x.bitLength <= 32))
  val io = IO(new Bundle {
    val pc = Input(UInt(32.W))
    val slots = Output(Vec(2, new Decoded))
    val valid = Output(Vec(2, Bool()))
  })
  // Pad to a power of two for indexing, but never wrap at the end of code.
  val width = math.max(1, log2Ceil(program.size))
  val rom = VecInit(program.padTo(1 << width, BigInt(19)).map(_.U(32.W)))
  for (i <- 0 until 2) {
    val index = (io.pc >> 2) +& i.U
    io.valid(i) := index < program.size.U
    val ins = Mux(io.valid(i), rom(index(width-1, 0)), NOP)
    val d = io.slots(i)
    d.inst := ins
    d.rs1 := ins(19,15)
    d.rs2 := ins(24,20)
    d.rd := ins(11,7)
    d.load := ins === LW
    d.store := ins === SW
    val regOp = Seq(ADD, SUB, AND, OR, XOR).map(p => ins === p).reduce(_ || _)
    val immOp = Seq(ADDI, ANDI, ORI, XORI).map(p => ins === p).reduce(_ || _)
    d.uses1 := regOp || immOp || d.load || d.store
    d.uses2 := regOp || d.store
    d.writes := (regOp || immOp || d.load) && d.rd =/= 0.U
    d.imm := Cat(Fill(20, ins(31)), ins(31,25), Mux(d.store, ins(11,7), ins(24,20)))
  }
}
