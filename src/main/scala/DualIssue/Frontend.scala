package DualIssue

import chisel3._
import chisel3.util._
import _root_.Core.Instructions._

// 每个槽输出一组组合信号。Bundle 只描述连线的组织方式，不会在取指和执行之间插入流水线寄存器。
class Decoded extends Bundle {
  val inst = UInt(32.W)
  val rs1 = UInt(5.W)
  val rs2 = UInt(5.W)
  val rd = UInt(5.W)
  val imm = UInt(32.W)
  val load = Bool()
  val store = Bool()
  // 位切片总能得到 5 位编号，是否真读、真写由下面三个标志决定。发射控制据此排除假相关。
  val uses1 = Bool()
  val uses2 = Bool()
  val writes = Bool()
}

// 两个槽按程序顺序分别取 PC 和 PC+4。即使第二槽随后被阻塞，仍保留它的译码结果供观察。
class Frontend(program: Seq[BigInt]) extends Module {
  require(program.nonEmpty && program.forall(x => x >= 0 && x.bitLength <= 32))
  val io = IO(new Bundle {
    val pc = Input(UInt(32.W))
    val slots = Output(Vec(2, new Decoded))
    val valid = Output(Vec(2, Bool()))
  })
  // Pad to a power of two for indexing, but never wrap at the end of code.
  // 例如 20 条指令需要 5 位下标。ROM 补到 32 项，填充值 19 即 0x00000013（addi x0,x0,0）。
  // 有效范围仍以原始程序长度为准，补齐部分不能作为软件 NOP 发射。
  val width = math.max(1, log2Ceil(program.size))
  val rom = VecInit(program.padTo(1 << width, BigInt(19)).map(_.U(32.W)))
  // Scala 在生成电路时展开循环，两个读口和两套译码逻辑在同一拍并行工作。
  for (i <- 0 until 2) {
    // PC 以字节计，ROM 以 32 位字计。先右移两位，再加槽号；+& 保留加法进位。
    // 先用完整下标判断越界，再截取 ROM 地址，防止程序结束后低位回绕到第 0 条。
    val index = (io.pc >> 2) +& i.U
    io.valid(i) := index < program.size.U
    val ins = Mux(io.valid(i), rom(index(width-1, 0)), NOP)
    val d = io.slots(i)
    d.inst := ins
    // R、I、S 型的 rs1 位置相同。I 型的 rs2 位置存立即数，S 型的 rd 位置也存立即数。
    d.rs1 := ins(19,15)
    d.rs2 := ins(24,20)
    d.rd := ins(11,7)
    d.load := ins === LW
    d.store := ins === SW
    val regOp = Seq(ADD, SUB, AND, OR, XOR).map(p => ins === p).reduce(_ || _)
    val immOp = Seq(ADDI, ANDI, ORI, XORI).map(p => ins === p).reduce(_ || _)
    d.uses1 := regOp || immOp || d.load || d.store
    // 只有寄存器运算和 SW 真读 rs2。例如 addi x6,x3,5 的位 24:20 为 5，却不依赖 x5。
    d.uses2 := regOp || d.store
    // 屏蔽所有写 x0 的请求，同时避免把 x0 当作 RAW 或 WAW 的生产者。
    d.writes := (regOp || immOp || d.load) && d.rd =/= 0.U
    // I、S 型共享立即数高 7 位。SW 的低 5 位取自 11:7，其余取自 24:20。
    // 复制符号位 20 次，把 12 位补码扩展到 32 位。R 型会选用寄存器操作数，忽略此输出。
    d.imm := Cat(Fill(20, ins(31)), ins(31,25), Mux(d.store, ins(11,7), ins(24,20)))
  }
}
