package DualIssue

import chisel3._
import chisel3.util._
import _root_.Core.Instructions._

object Program {
  def read(path: String): Vector[BigInt] =
    scala.util.Using.resource(scala.io.Source.fromFile(path)) { file =>
      file.getLines().map(_.trim).filter(_.nonEmpty).map(BigInt(_, 16)).toVector
    }
}

class LaneTrace extends Bundle {
  val decoded = new Decoded
  val issued = Bool()
  // Preserve the decoded candidate for debugging; bubbles display ADDI x0,x0,0.
  val issuedInst = UInt(32.W)
  val a, b, alu, wb = UInt(32.W)
  val regWrite, memWrite = Bool()
}

class Conflicts extends Bundle {
  val regRaw, regWaw, memRaw, memWaw, twoStores = Bool()
}

class Top(program: Seq[BigInt], protect: Boolean = true) extends Module {
  val io = IO(new Bundle {
    val hazards = Output(new Conflicts)
    val pc = Output(UInt(32.W))
    val done = Output(Bool())
    val lane = Output(Vec(2, new LaneTrace))
    val inspect = Input(UInt(32.W)) // byte address
    val data = Output(UInt(32.W))
    val regs = Output(Vec(32, UInt(32.W)))
  })
  val pc = RegInit(0.U(32.W))
  val front = Module(new Frontend(program))
  front.io.pc := pc
  val d = front.io.slots
  val valid = front.io.valid
  io.pc := pc
  io.done := !valid(0)
  val rf = RegInit(VecInit(Seq.fill(32)(0.U(32.W))))
  io.regs := rf
  val mem = Mem(16384, UInt(32.W))
  io.data := mem(io.inspect(15,2))
  val lanes = io.lane
  for (i <- 0 until 2) {
    val l = lanes(i)
    val op = d(i).inst
    l.decoded := d(i)
    l.a := rf(d(i).rs1)
    l.b := rf(d(i).rs2)
    val rhs = Mux(d(i).uses2 && !d(i).store, l.b, d(i).imm)
    l.alu := MuxCase(l.a + rhs, Seq(
      (op === SUB) -> (l.a - rhs),
      ((op === AND) || (op === ANDI)) -> (l.a & rhs),
      ((op === OR) || (op === ORI)) -> (l.a | rhs),
      ((op === XOR) || (op === XORI)) -> (l.a ^ rhs)
    ))
    l.wb := Mux(d(i).load, mem(l.alu(15,2)), l.alu)
  }
  // One physical store port. Re-fetch the younger store next cycle.
  val h = io.hazards
  val older = d(0)
  val younger = d(1)
  h.regRaw := older.writes && (
    (younger.uses1 && older.rd === younger.rs1) ||
    (younger.uses2 && older.rd === younger.rs2))
  h.regWaw := older.writes && younger.writes && older.rd === younger.rd
  val sameWord = lanes(0).alu(15,2) === lanes(1).alu(15,2)
  h.memRaw := older.store && younger.load && sameWord
  h.twoStores := older.store && younger.store
  h.memWaw := h.twoStores && sameWord
  // Store-port arbitration remains active even in the teaching demo.
  val blocked = h.twoStores || (protect.B && (h.regRaw || h.regWaw || h.memRaw))
  val second = valid(1) && !blocked
  when(valid(0)) { pc := pc + Mux(second, 8.U, 4.U) }
  for (i <- 0 until 2) {
    val l = lanes(i)
    l.issued := (if (i == 0) valid(0) else second) && !reset.asBool
    l.issuedInst := Mux(l.issued, d(i).inst, NOP)
    l.regWrite := l.issued && d(i).writes
    l.memWrite := l.issued && d(i).store
    when(l.regWrite) { rf(d(i).rd) := l.wb }
  }
  val writer = Mux(lanes(0).memWrite, lanes(0), lanes(1))
  when(writer.memWrite) { mem(writer.alu(15,2)) := writer.b }
}
