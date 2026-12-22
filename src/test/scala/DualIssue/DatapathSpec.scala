package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

class DatapathSpec extends AnyFlatSpec with ChiselScalatestTester {
  "Datapath" should "execute all nine arithmetic operations and suppress writes to x0" in {
    val program = Seq("00700093","00300113", // x1=7, x2=3
      "002081b3","40208233", // add, sub
      "0020f2b3","0020e333", // and, or
      "0020c3b3","0020f413", // xor, andi
      "0080e493","fff0c513", // ori, xori
      "00100013","00200013").map(BigInt(_,16))
    test(new Top(program)) { c =>
      c.clock.step(5)
      for (i <- 0 until 2) c.io.lane(i).regWrite.expect(false.B)
      c.clock.step()
      Seq(0L,7L,3L,10L,4L,3L,7L,4L,2L,15L,0xfffffff8L).zipWithIndex.foreach {
        case (value,index) => c.io.regs(index).expect(value.U)
      }
      c.io.done.expect(true.B)
    }
  }
  it should "convert byte addresses on both lanes and hold the PC at completion" in {
    val program = Seq("00800093","02a00113","00000013","fe20ae23",
      "00402183","ffc0a203","00302423").map(BigInt(_,16))
    test(new Top(program)) { c =>
      c.io.inspect.poke(4.U)
      c.clock.step(2)
      c.io.data.expect(42.U)
      c.clock.step()
      c.io.regs(3).expect(42.U)
      c.io.regs(4).expect(42.U)
      c.io.lane(1).issued.expect(false.B)
      c.clock.step(2)
      c.io.inspect.poke(8.U)
      c.io.data.expect(42.U)
      c.io.pc.expect(28.U)
    }
  }
}
