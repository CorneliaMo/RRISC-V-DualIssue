package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class SystemSpec extends AnyFlatSpec with ChiselScalatestTester {
  // 本辅助函数默认关闭保护以复现错误，Top 自身默认开启。三个用例各自生成一份 Top.vcd。
  private def runImage(name: String, cycles: Int, expected: Int, protect: Boolean = false): Unit = {
    val image = Program.read(s"src/hex/$name.hex")
    test(new Top(image, protect)).withAnnotations(Seq(WriteVcdAnnotation)) { c =>
      c.io.inspect.poke(0x110.U)
      val a = c.io.lane(0)
      val b = c.io.lane(1)
      for (cycle <- 0 until cycles) {
        c.io.pc.expect((if (protect && cycle == 9) 68 else 8 * cycle).U)
        // 从 0 计数的第 8 拍对应 PC=0x40。候选 SW 保留原编码，但不得把旧 x5=0x1F 写进内存。
        if (protect && cycle == 8) {
          c.io.hazards.regRaw.expect(true.B)
          b.decoded.inst.expect("h00552823".U) // sw t0,16(a0) is still a candidate
          b.issuedInst.expect("h00000013".U)
          b.issued.expect(false.B)
          b.memWrite.expect(false.B)
        }
        // PC 只前进 4 字节，同一条 SW 在第一槽重发，此时已能读到 XOR 的结果 0x14E。
        if (protect && cycle == 9) {
          a.issuedInst.expect("h00552823".U) // replay in the older slot
          a.memWrite.expect(true.B)
          b.issued.expect(false.B)
          b.issuedInst.expect(19.U)
        }
        if (cycle == 0) {
          a.issuedInst.expect("h10000513".U)
          b.issuedInst.expect("h00a00293".U)
          a.a.expect(0.U)
          b.a.expect(0.U)
          a.decoded.imm.expect(256.U)
          b.decoded.imm.expect(10.U)
        }
        // SW 看写数据 b，LW 看写回值 wb。两次地址都应为 0x104，数据均为十进制 20。
        if (cycle == 2) {
          a.memWrite.expect(true.B)
          a.alu.expect(0x104.U)
          a.b.expect(20.U)
        }
        if (cycle == 5) {
          a.alu.expect(0x104.U)
          a.wb.expect(20.U)
        }
        // ADD 与 ANDI 在同一拍产生两个有效写回，程序结束后再核对 x30、x31 的实际值。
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
      // 即使 SW 写错，XOR 仍会正确更新 x5。必须再检查 io.data 才能区分三组实验。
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
        lane.issuedInst.expect(19.U)
        lane.regWrite.expect(false.B)
        lane.memWrite.expect(false.B)
      }
      println(f"$name mem[0x110]=0x${c.io.data.peek().litValue.toInt}%x")
    }
  }
  "Issue trace" should "distinguish reset and tail bubbles from an issued software NOP" in {
    test(new Top(Seq[BigInt](0x00100093, 19, 0x00200113))) { c =>
      c.reset.poke(true.B)
      c.clock.step()
      for (lane <- c.io.lane) {
        lane.issued.expect(false.B)
        lane.issuedInst.expect(19.U)
      }
      c.reset.poke(false.B)
      val younger = c.io.lane(1)
      younger.issued.expect(true.B)
      younger.issuedInst.expect(19.U)
      c.clock.step()
      c.io.lane(0).issuedInst.expect(0x00200113.U)
      younger.issued.expect(false.B)
      younger.issuedInst.expect(19.U)
    }
  }

  // 334 即 0x14E，31 即旧值 0x1F。第二组故意验证缺少保护时的错误结果，第三组用相同程序验证修复。
  "System" should "store the XOR result with software padding" in runImage("dual",10,334)
  it should "expose a stale store without padding" in runImage("raw",9,31)
  it should "replay the dependent store with protection" in runImage("raw",10,334,true)
}
