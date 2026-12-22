package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

/** Compare each retirement group to scalar RV32 semantics. */
class ReferenceSpec extends AnyFlatSpec with ChiselScalatestTester {
  "Protected core" should "match sequential execution across mixed dependencies" in {
    val rng = new scala.util.Random(20261222L)
    val init = (0 until 8).map(i => (i << 9) | 0x2023) // sw x0,4*i(x0)
    val ops = (0 until 96).map { _ =>
      val r = rng.nextInt(8) << 7
      val s = rng.nextInt(8) << 15
      val t = rng.nextInt(8) << 20
      val offset = rng.nextInt(8) * 4
      rng.nextInt(4) match {
        case 0 => t | (offset << 7) | 0x2023
        case 1 => (offset << 20) | r | 0x2003
        case 2 => t | s | r | Seq(0x33,0x40000033,0x4033,0x6033,0x7033)(rng.nextInt(5))
        case _ => (rng.nextInt(4096) << 20) | s | r |
          Seq(0x13,0x4013,0x6013,0x7013)(rng.nextInt(4))
      }
    }
    val words = init ++ ops
    val rf = Array.fill(32)(0)
    val mem = Array.fill(8)(0)
    def unsigned(x: Int): Long = x.toLong & 0xffffffffL
    def execute(w: Int): Unit = {
      val rd = (w >>> 7) & 31
      val a = rf((w >>> 15) & 31)
      val b = rf((w >>> 20) & 31)
      val opcode = w & 127
      if (opcode == 0x23) mem(rd / 4) = b // generated stores have zero high offset
      else if (rd != 0) {
        val rhs = if (opcode == 0x13) w >> 20 else b
        rf(rd) = if (opcode == 3) mem((w >> 20) / 4)
        else ((w >>> 12) & 7) match {
          case 0 if opcode == 0x33 && (w >>> 30) == 1 => a - rhs
          case 0 => a + rhs
          case 4 => a ^ rhs
          case 6 => a | rhs
          case 7 => a & rhs
        }
      }
    }
    test(new Top(words.map(w => BigInt(unsigned(w))))) { c =>
      var pos = 0
      while (pos < words.size) {
        c.io.pc.expect((pos * 4).U)
        c.io.lane(0).issued.expect(true.B)
        val count = if (c.io.lane(1).issued.peek().litToBoolean) 2 else 1
        require(pos + count <= words.size)
        words.slice(pos, pos + count).foreach(execute)
        pos += count
        c.clock.step()
        for (r <- 0 until 32) c.io.regs(r).expect(unsigned(rf(r)).U)
        for (i <- 0 until math.min(pos,8)) {
          c.io.inspect.poke((i * 4).U)
          c.io.data.expect(unsigned(mem(i)).U)
        }
      }
      c.io.done.expect(true.B)
    }
  }
}
