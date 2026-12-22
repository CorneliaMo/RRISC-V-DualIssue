package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class SystemSpec extends AnyFlatSpec with ChiselScalatestTester {
  private def runImage(name: String, cycles: Int, expected: Int, protect: Boolean = false): Unit = {
    val image = Program.read(s"src/hex/$name.hex")
    test(new Top(image, protect)).withAnnotations(Seq(WriteVcdAnnotation)) { c =>
      c.io.inspect.poke(0x110.U)
      val a = c.io.lane(0)
      val b = c.io.lane(1)
      for (cycle <- 0 until cycles) {
        c.io.pc.expect((if (protect && cycle == 9) 68 else 8 * cycle).U)
        if (protect && cycle == 8) {
          c.io.hazards.regRaw.expect(true.B)
          b.issued.expect(false.B)
          b.memWrite.expect(false.B)
        }
        if (cycle == 0) {
          a.a.expect(0.U)
          b.a.expect(0.U)
          a.decoded.imm.expect(256.U)
          b.decoded.imm.expect(10.U)
        }
        if (cycle == 2) {
          a.memWrite.expect(true.B)
          a.alu.expect(0x104.U)
          a.b.expect(20.U)
        }
        if (cycle == 5) {
          a.alu.expect(0x104.U)
          a.wb.expect(20.U)
        }
        if (cycle == 7) {
          a.regWrite.expect(true.B)
          b.regWrite.expect(true.B)
          a.wb.expect(0x141.U)
          b.wb.expect(15.U)
        }
        println(f"$name cycle=$cycle pc=0x${c.io.pc.peek().litValue.toInt}%04x " +
          c.io.lane.map(l => f"inst=${l.decoded.inst.peek().litValue.toLong}%08x wb=${l.wb.peek().litValue.toLong}%08x store=${l.memWrite.peek().litValue.toInt}%d").mkString(" | "))
        c.clock.step()
      }
      c.io.done.expect(true.B)
      c.io.regs(5).expect(0x14e.U)
      c.io.regs(30).expect(0x141.U)
      c.io.regs(31).expect(15.U)
      c.io.data.expect(expected.U)
      // Leave a full idle cycle in VCD and check quiescence after retirement.
      val endPC = c.io.pc.peek().litValue
      c.clock.step()
      c.io.pc.expect(endPC.U)
      c.io.data.expect(expected.U)
      for (lane <- c.io.lane) {
        lane.issued.expect(false.B)
        lane.regWrite.expect(false.B)
        lane.memWrite.expect(false.B)
      }
      println(f"$name mem[0x110]=0x${c.io.data.peek().litValue.toInt}%x")
    }
  }
  "System" should "store the XOR result with software padding" in runImage("dual",10,334)
  it should "expose a stale store without padding" in runImage("raw",9,31)
  it should "replay the dependent store with protection" in runImage("raw",10,334,true)
}
