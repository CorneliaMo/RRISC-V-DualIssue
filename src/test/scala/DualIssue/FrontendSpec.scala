package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class FrontendSpec extends AnyFlatSpec with ChiselScalatestTester {
  "Frontend" should "decode adjacent words, negative offsets and the odd tail" in {
    // 前两条 ADDI 分别写 x10 和 x5。末条 sw x5,-4(x10) 同时检验负偏移拼接与奇数长度边界。
    val words = Seq("10000513","00a00293","00552023","01400293","fe552e23").map(BigInt(_,16))
    test(new Frontend(words)) { c =>
      c.io.pc.poke(0.U)
      for (i <- 0 until 2) {
        val d = c.io.slots(i)
        d.inst.expect(words(i).U)
        d.rs1.expect(0.U)
        d.rd.expect(Seq(10,5)(i).U)
        d.imm.expect(Seq(256,10)(i).U)
        d.uses2.expect(false.B)
      }
      c.io.pc.poke(8.U)
      c.io.slots(0).rs2.expect(5.U)
      c.io.slots(1).imm.expect(20.U)
      c.io.pc.poke(16.U)
      c.io.slots(0).imm.expect("hfffffffc".U)
      c.io.valid(1).expect(false.B)
      c.io.slots(1).inst.expect(19.U)
      // 下标 8 的低三位为零，必须用完整下标拒绝这次访问，避免把首条指令再次发射。
      c.io.pc.poke(32.U)
      c.io.valid(0).expect(false.B)
    }
  }
}
