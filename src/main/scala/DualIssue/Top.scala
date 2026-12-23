package DualIssue

import chisel3._
import chisel3.util._
import _root_.Core.Instructions._

// 构建硬件前由 Scala 读取机器码，每行一个十六进制字。带汇编注释的 .asm.hex 仅供对照。
object Program {
  def read(path: String): Vector[BigInt] =
    scala.util.Using.resource(scala.io.Source.fromFile(path)) { file =>
      file.getLines().map(_.trim).filter(_.nonEmpty).map(BigInt(_, 16)).toVector
    }
}

// 波形中 lane_0 对应较早指令，lane_1 对应较晚指令。即使未发射，组合通路也可能有计算结果。
class LaneTrace extends Bundle {
  val decoded = new Decoded
  val issued = Bool()
  // Preserve the decoded candidate for debugging; bubbles display ADDI x0,x0,0.
  val issuedInst = UInt(32.W)
  // a、b 是寄存器读口值；alu 是运算结果或访存地址；wb 仅在 regWrite 有效时写入 rd。
  val a, b, alu, wb = UInt(32.W)
  val regWrite, memWrite = Bool()
}

class Conflicts extends Bundle {
  val regRaw, regWaw, memRaw, memWaw, twoStores = Bool()
}

// 单周期顺序双发射。两槽读取同一份周期初状态，在时钟沿提交写入并更新 PC。
// protect 是生成电路时的 Scala 参数。关闭后可复现数据冒险，单写口仲裁仍然生效。
class Top(program: Seq[BigInt], protect: Boolean = true) extends Module {
  val io = IO(new Bundle {
    val hazards = Output(new Conflicts)
    val pc = Output(UInt(32.W))
    val done = Output(Bool())
    val lane = Output(Vec(2, new LaneTrace))
    val inspect = Input(UInt(32.W)) // byte address
    val data = Output(UInt(32.W))
    val regs = Output(Vec(32, UInt(32.W)))
  })
  val pc = RegInit(0.U(32.W))
  val front = Module(new Frontend(program))
  front.io.pc := pc
  val d = front.io.slots
  val valid = front.io.valid
  io.pc := pc
  // 顺序程序没有跳转。第一槽已越界时，第二槽也必然无效，PC 随后保持。
  io.done := !valid(0)
  // 两槽共享 32 个寄存器。下方循环展开为四路组合读、两路条件写。
  // 复位清零与前端禁止写 x0 共同保证所有读口读到的 x0 恒为零。
  val rf = RegInit(VecInit(Seq.fill(32)(0.U(32.W))))
  io.regs := rf
  // 16384 个 32 位字共 64 KiB。实验只支持范围内的对齐访问，取地址位 15:2 作字下标。
  // 例如 0x104 对应下标 0x41。没有越界或对齐异常处理，高位和最低两位会被忽略。
  val mem = Mem(16384, UInt(32.W))
  // 测试专用只读口，与两槽的 LW 读口独立。系统测试固定观察 a0+16，即字节地址 0x110。
  io.data := mem(io.inspect(15,2))
  val lanes = io.lane
  for (i <- 0 until 2) {
    val l = lanes(i)
    val op = d(i).inst
    l.decoded := d(i)
    l.a := rf(d(i).rs1)
    l.b := rf(d(i).rs2)
    // R 型使用 b，立即数运算和访存使用 imm。SW 虽读 rs2，但 b 要送往写数据口，
    // 例如 sw t0,4(a0) 的地址为 a0+4，写入的内容才是 t0。
    val rhs = Mux(d(i).uses2 && !d(i).store, l.b, d(i).imm)
    // 默认加法同时承担 ADD、ADDI 和 LW/SW 的地址计算。其余运算按指令匹配选择。
    l.alu := MuxCase(l.a + rhs, Seq(
      (op === SUB) -> (l.a - rhs),
      ((op === AND) || (op === ANDI)) -> (l.a & rhs),
      ((op === OR) || (op === ORI)) -> (l.a | rhs),
      ((op === XOR) || (op === XORI)) -> (l.a ^ rhs)
    ))
    // LW 在同一周期组合读出内存。SW 的 wb 会显示地址，但它没有寄存器写使能。
    l.wb := Mux(d(i).load, mem(l.alu(15,2)), l.alu)
  }
  // One physical store port. Re-fetch the younger store next cycle.
  val h = io.hazards
  val older = d(0)
  val younger = d(1)
  // 寄存器 RAW：同拍没有从槽 0 到槽 1 的转发。较晚指令若要读较早指令的新结果，必须等一拍。
  // 例如 XOR 写 x5，紧随的 SW 从 rs2 读 x5。若依赖的是地址基址，uses1 也会捕获。
  h.regRaw := older.writes && (
    (younger.uses1 && older.rd === younger.rs1) ||
    (younger.uses2 && older.rd === younger.rs2))
  // 寄存器 WAW：两路写同一 rd 时拆成两拍，保证后写者生效。
  // WAR 可并行，例如先 SW 读 t0、后 ADDI 写 t0，SW 在写入沿前已经取到旧值。
  h.regWaw := older.writes && younger.writes && older.rd === younger.rd
  // 用实际字下标比较地址。不同基址与偏移也可能指向同一个字。
  // 先 SW 后同址 LW 需等写入完成；先 LW 后 SW 在本设计中可先读旧值再写入。
  val sameWord = lanes(0).alu(15,2) === lanes(1).alu(15,2)
  h.memRaw := older.store && younger.load && sameWord
  // 同址双 SW 属于内存 WAW。异址双 SW 也争用唯一写端口，因此 twoStores 覆盖两种情况。
  h.twoStores := older.store && younger.store
  h.memWaw := h.twoStores && sameWord
  // Store-port arbitration remains active even in the teaching demo.
  // memWaw 已包含在 twoStores 内。关闭保护只解除数据相关限制，不会增加第二个写端口。
  val blocked = h.twoStores || (protect.B && (h.regRaw || h.regWaw || h.memRaw))
  val second = valid(1) && !blocked
  // 双发射前进 8 字节，单发射只前进 4 字节。若 PC=0x40 的 XOR 阻塞了 0x44 的 SW，
  // 下一拍从 0x44 重新取 SW 到槽 0。只关写使能却仍加 8 会永久跳过这条 SW。
  when(valid(0)) { pc := pc + Mux(second, 8.U, 4.U) }
  for (i <- 0 until 2) {
    val l = lanes(i)
    // valid 表示程序中确有这条指令，issued 还要排除复位和第二槽阻塞。
    l.issued := (if (i == 0) valid(0) else second) && !reset.asBool
    // 仅用于波形显示：软件 NOP 与气泡都显示 0x00000013，前者 issued=1，后者为 0。
    // 真正阻止气泡改变状态的是下方两个写使能，decoded.inst 仍可查看原候选指令。
    l.issuedInst := Mux(l.issued, d(i).inst, NOP)
    l.regWrite := l.issued && d(i).writes
    l.memWrite := l.issued && d(i).store
    when(l.regWrite) { rf(d(i).rd) := l.wb }
  }
  // 发射控制保证至多一个 memWrite 为真。地址和数据必须选自同一槽，两槽均无写请求时保持内存。
  val writer = Mux(lanes(0).memWrite, lanes(0), lanes(1))
  when(writer.memWrite) { mem(writer.alu(15,2)) := writer.b }
}
