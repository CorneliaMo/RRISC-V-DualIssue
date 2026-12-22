package SingleIssue
import chisel3._
import chisel3.stage.ChiselStage
class Top(memoryFile: String = "src/hex/memory.txt") extends Module {
  val core = Module(new Core())
  val memory = Module(new Memory(memoryFile))
  core.io.imem <> memory.io.imem
  core.io.dmem <> memory.io.dmem
}
object Top extends App {
  (new ChiselStage).emitVerilog(new Top(), args)
}
