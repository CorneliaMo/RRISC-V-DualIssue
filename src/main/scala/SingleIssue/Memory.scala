package SingleIssue

import chisel3._
import chisel3.util._
import chisel3.util.experimental.loadMemoryFromFileInline
import _root_.Core.Constants._

class IMemPortIO extends Bundle {
  val addr = Input(UInt(32.W))
  val inst = Output(UInt(32.W))
}

class DMemPortIO extends Bundle {
  val addr = Input(UInt(32.W))
  val read_data = Output(UInt(32.W))
  val write_enable = Input(Bool())
  val write_data = Input(UInt(32.W))
}

class Memory(memoryFile: String = "") extends Module {
  val io = IO(new Bundle {
    val imem = new IMemPortIO()
    val dmem = new DMemPortIO()
  })

  val imem = Mem(16384, UInt(WORD_LEN.W))
  val dmem = Mem(16384, UInt(WORD_LEN.W))

  if (memoryFile.nonEmpty) {
    loadMemoryFromFileInline(imem, memoryFile)
  }

  io.imem.inst := imem(io.imem.addr(13, 0))
  io.dmem.read_data := dmem(io.dmem.addr(13, 0))

  when(io.dmem.write_enable) {
    dmem(io.dmem.addr(13, 0)) := io.dmem.write_data
  }
}
