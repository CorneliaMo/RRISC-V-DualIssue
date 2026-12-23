package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class HazardSpec extends AnyFlatSpec with ChiselScalatestTester {
  private def check(words: String)(body: Top => Unit): Unit =
    test(new Top(words.split(" ").map(BigInt(_,16)).toVector)) { c =>
      c.io.inspect.poke(0.U)
      body(c)
    }

  "Issue" should "serialize true RAW and WAW, allowing WAR and immediate aliases" in {
    // 先由 x1 的 RAW 触发重发，随后两条指令都写 x2，按顺序得到 6、7。
    // 再检查立即数 2 不会被当成 x2，最后验证先读 x3 再写 x3 的 WAR 可以并行。
    check("00500093 00108113 00700113 00200193 00118293 00600193") { c =>
      c.io.hazards.regRaw.expect(true.B)
      c.io.lane(1).regWrite.expect(false.B)
      c.clock.step()
      c.io.pc.expect(4.U)
      c.io.hazards.regWaw.expect(true.B)
      c.clock.step()
      c.io.regs(2).expect(6.U)
      c.io.hazards.regRaw.expect(false.B) // addi x3,x0,2 has no rs2
      c.io.lane(1).issued.expect(true.B)
      c.clock.step()
      c.io.regs(2).expect(7.U)
      c.io.lane(1).issued.expect(true.B)
      c.clock.step()
      c.io.regs(5).expect(3.U)
      c.io.regs(3).expect(6.U)
      c.io.done.expect(true.B)
    }
  }
  it should "compare physical words and replay same-address loads and stores" in {
    // 同址 SW→LW 必须等写入 5 后再读。后面的同址双 SW 分两拍提交，观察口先看到 5 再看到 9。
    check("00500093 00900113 00102023 00002183 00000013 00102023 00202023") { c =>
      c.clock.step()
      c.io.hazards.memRaw.expect(true.B)
      c.io.lane(1).issued.expect(false.B)
      c.clock.step(2)
      c.io.regs(3).expect(5.U)
      c.io.hazards.memWaw.expect(true.B)
      c.io.lane(1).memWrite.expect(false.B)
      c.clock.step()
      c.io.data.expect(5.U)
      c.clock.step()
      c.io.data.expect(9.U)
    }
  }
  it should "arbitrate independent stores then read the older value before overwrite" in {
    // 地址 0 和 4 不同，两条 SW 只争用写端口。最后的同址 LW→SW 应读到旧值 5，再覆盖为 9。
    check("00500093 00900113 00102023 00202223 00002183 00002203 00202023") { c =>
      c.clock.step()
      c.io.hazards.twoStores.expect(true.B)
      c.io.hazards.memWaw.expect(false.B)
      c.clock.step()
      c.io.lane(1).issued.expect(true.B)
      c.clock.step()
      c.io.lane(1).issued.expect(true.B)
      c.clock.step()
      c.io.regs(3).expect(5.U)
      c.io.regs(4).expect(5.U)
      c.io.data.expect(9.U)
      c.io.inspect.poke(4.U)
      c.io.data.expect(9.U)
    }
  }
}
