package DualIssue

import chisel3._
import chiseltest._
import org.scalatest.flatspec.AnyFlatSpec

/** Compare each retirement group to scalar RV32 semantics. */
class ReferenceSpec extends AnyFlatSpec with ChiselScalatestTester {
  "Protected core" should "match sequential execution across mixed dependencies" in {
    // 固定种子便于复现。先用 8 条 SW 清零将要访问的字，再在小范围寄存器和地址中生成混合指令。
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
      // 这里的 rd 只是位 11:7。生成的 SW 基址为 x0，偏移为 0 到 28 的 4 的倍数，
      // 因此这五位就包含完整字节偏移，除以 4 才是参考数组下标。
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
        // 根据实际发射数让参考模型按程序顺序执行一或两条，再跨过硬件写入沿比较状态。
        // 只核对已经初始化的内存字，避免依赖未写入存储单元的初值。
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
