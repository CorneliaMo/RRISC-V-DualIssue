# RRISC-V-DualIssue

基于实验四单周期核的顺序双发射处理器。保留 [SingleIssue](src/main/scala/SingleIssue) 作为基线。双发射默认检测冲突，可关闭保护复现 RAW 错误。

## 运行

使用 JDK 21、sbt 1.9.9、Scala 2.13.12、Chisel 3.6.1 和 ChiselTest 0.6.2。全量测试还需 Verilator、make 和 C++ 编译器。GTKWave 用于查看波形。首次构建需要下载依赖。

```bash
sbt clean test
sbt 'testOnly DualIssue.SystemSpec'
for file in test_run_dir/System*/Top.vcd; do
  gtkwave "$file" docs/system.gtkw &
done
```

[实现计划](PLAN.md) · [前端](src/main/scala/DualIssue/Frontend.scala) · [执行与发射控制](src/main/scala/DualIssue/Top.scala) · [测试](src/test/scala/DualIssue) · [仿真日志](docs/simulation.log)

## 数据通路

```mermaid
flowchart TD
  PC[PC 寄存器] --> ROM[双读指令 ROM]
  ROM --> A[槽 1 译码与立即数]
  ROM --> B[槽 2 译码与立即数]
  A --> RF[4 读 2 写寄存器组]
  B --> RF
  RF --> X[ALU 1]
  RF --> Y[ALU 2]
  A --> X
  B --> Y
  X --> H[相关检测与发射控制]
  Y --> H
  A --> H
  B --> H
  H -->|保持或加 4 或加 8| PC
  H -->|写使能| M[数据内存与写口仲裁]
  X --> M
  Y --> M
  RF -->|存储数据| M
  M --> W[两路写回选择]
  X --> W
  Y --> W
  H -->|写使能| W
  W --> RF
```

### 任务 1 · 双取指与译码

PC 是字节地址，ROM 按字索引。两个候选槽读取 PC/4 和 PC/4+1。每槽独立提取 rs1、rs2、rd，I 型取高 12 位，S 型拼接位 31–25 与 11–7，再符号扩展。R 型忽略立即数字段。超出程序长度的槽输出 NOP 且无效。两条都发射时 PC 增加 8，只发射一条时增加 4，结束后保持。

按勘误检查指令 1/2。首周期 PC 为 0，机器码 10000513 和 00a00293 都读取 x0，得到 0，加上 0x100 和 10 后分别写入 x10 和 x5。下一周期 PC 为 8，实际指令 3/4 为 SW 与 ADDI。波形含复位，按 reset 解除后的有效周期计数。

#### 在 GTKWave 中区分候选指令、软件 NOP 和气泡

对照每槽的 `decoded_inst`、`issued` 和 `issuedInst`。后者仅供观察，未发射时显示标准 NOP。软件 NOP 和硬件气泡的编码相同，可用 issued 区分。

| 场景 | decoded_inst | issued | issuedInst |
|---|---|---:|---|
| 软件 NOP | 00000013 | 1 | 00000013 |
| 开启保护，PC=0x40，槽 2 因 RAW 暂停 | 00552823 | 0 | 00000013 |
| 下一拍 PC=0x44，槽 1 重发 SW | 00552823 | 1 | 00552823 |
| 程序末尾的无效槽 | 00000013 | 0 | 00000013 |

### 任务 2 · 双执行与写回

ADD、SUB、AND、OR、XOR 和 ADDI、ANDI、ORI、XORI 共用两套 ALU。LW、SW 以基址加偏移得到字节地址，两路均取位 15–2 索引 16384 个字。仅支持 64 KiB 范围内对齐的字访问，无越界或对齐异常处理。两路读端口供 LW 使用，另设只读观察口 inspect。SW 使用 rs2 的旧值，时钟沿提交。LW 选择内存数据写回，其余写寄存器指令选择 ALU 结果。

第 3 个有效周期 SW 向 0x104 写 20，第 6 个周期 LW 读回 20。第 8 个周期 ADD 与 ANDI 同时使能写回，x30 得 0x141，x31 得 0xF。译码排除 rd=0，DatapathSpec 另用两条非零结果写 x0 验证双口均被屏蔽。

### 任务 3 · 系统对照

[汇编](src/hex/dual.asm) 与 [原机器码](src/hex/dual.hex) 共 20 条。删除两条 NOP 后得到 [18 条机器码](src/hex/raw.hex)。计算结果为 ((10 | 20) + 0x123) XOR (0x1F AND 0xF) = 0x14E。验证地址为 0x100 + 16 = 0x110，即字下标 0x44。

| 程序 | 硬件保护 | 有效周期 | 最终 x5 | 内存 0x110 |
|---|---|---:|---:|---:|
| 带 NOP | 关 | 10 | 0x14E | 0x14E |
| 去 NOP | 关 | 9 | 0x14E | 0x1F |
| 去 NOP | 开 | 10 | 0x14E | 0x14E |

去掉 NOP 后，PC=0x40 的 XOR 与 PC=0x44 的 SW 同周期读寄存器。无保护时 SW 读到旧 x5，最终寄存器正确也无法修复已写入的内存。开启保护后，第二槽写使能为 0，下周期从 0x44 重新取 SW。测试额外观察一个空闲周期，检查结束后无副作用。

### 任务 4 · 发射控制

| 情况 | 检测与处理 |
|---|---|
| 寄存器 RAW | 槽 1 有效目的与槽 2 真正读取的 rs1 或 rs2 相同。覆盖 SW 的地址和数据，排除立即数低位误判。 |
| 寄存器 WAW | 两个有效写端口目的相同，按程序次序分两拍写，年轻指令最后生效。 |
| 内存 RAW | 较早 SW、较晚 LW 访问同一物理字时推迟 LW。若基址尚未产生，寄存器 RAW 已先阻止发射。 |
| 内存 WAW | 两个 SW 同址时顺序写入。异址双 SW 也因共享单写口分拍执行。 |

任一受保护冲突都只提交槽 1。槽 2 保留候选译码方便观察，issued 为假，等效于气泡。寄存器 WAR 和先读后写同址内存允许并行，因为组合读发生在时钟沿写入之前。教学模式 protect=false 仅供对照，仍保留双 SW 仲裁，其他相关性不保证正确。

HazardSpec 检查四类冲突和重发。ReferenceSpec 以固定种子生成 8 条初始化和 96 条混合指令，逐周期对照独立顺序模型。该示例中硬件重发与软件填充同为 10 拍，收益在于免去显式 NOP 并保证结果正确。

### 选做 · BEQ 扩展分析

译码增加 BEQ，标记两个源寄存器均有效，关闭寄存器和内存写回。构造符号扩展的 B 型偏移 {inst[31], inst[7], inst[30:25], inst[11:8], 0}，以分支自己的 PC 相加得到目标。比较两个源值是否相等。

保守方案让 BEQ 独占一拍。若它在槽 2，仅发射槽 1，PC 加 4 后重新取分支。若在槽 1，取消槽 2，成立则选目标，否则选分支 PC 加 4。这样前一条产生的源值已写回，也不会提交错误路径上的存储。若允许槽 2 同发分支，目标基址应为组首 PC 加 4，且须先检查 RAW。当前实现仅覆盖规定的 11 条指令。

## 小结

本次改造中，两个 ALU 解决独立指令并行执行，发射控制决定哪些结果可以提交。三组仿真说明，验证必须同时观察寄存器写回和内存副作用。处理冲突时，屏蔽第二槽写入和调整下一 PC 缺一不可。

## 仿真证据

以下为 GTKWave 载入三次 SystemSpec 仿真生成的 VCD。每张图末尾额外保留一个空闲周期，观察 io_data 与 io_done。终端显示从同次全量构建中提取的逐周期日志和测试统计。

### 软件 NOP 隔开 XOR 和 SW

![带 NOP 的波形](docs/store.png)

### 删除 NOP 后写入旧值

![未保护的波形](docs/expose.png)

### 硬件检测后重发 SW

![保护模式波形](docs/replay.png)

### 终端结果

![仿真日志和全量测试结果](docs/term.png)
