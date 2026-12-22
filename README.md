# RRISC-V 实验四 SBT 工程

基于实验报告的 11 条指令单周期实现，保留原始端口。独立工程版本选择：JDK 17（推荐）、SBT 1.9.9、Scala 2.13.10、Chisel 3.6.1、ChiselTest 0.6.2。测试使用 Verilator，需安装 Verilator、make、C++ 编译器。Windows 推荐 WSL2 Ubuntu：`sudo apt install openjdk-17-jdk verilator build-essential gtkwave`（SBT 另行安装）。在本工程根目录执行。首次 SBT 运行需要网络下载依赖。

## 任务 2：截图

- 源码截图：`src/main/scala/SingleIssue/Core.scala` 中 IF、ID、EXE、MEM、WB 五个注释区域。
- 生成 Verilog（可选）：`sbt "runMain SingleIssue.Top --target-dir generated"`
- 仿真并生成 VCD：`sbt "testOnly SingleIssue.SingleIssueTest"`
- 查找波形：`find test_run_dir -name '*.vcd'`
- 用 GTKWave 打开找到的 Top.vcd（例如 `gtkwave test_run_dir/SingleIssue_should_pass/Top.vcd`，以实际路径为准）。

测试已显式加入 WriteVcdAnnotation，无需额外命令行参数。展开 Top/core 层级（Verilator 可能还有 TOP 层）。按 IF、ID、EXE、MEM、WB 分组添加：

| 环节 | 信号 |
|---|---|
| IF | clock, reset, pc_reg, io_imem_addr, inst |
| ID | rs1_addr, rs2_addr, wb_addr, rs1_data, rs2_data, imm_i_sext, imm_s_sext |
| EXE | alu_out |
| MEM | io_dmem_addr, io_dmem_write_enable, io_dmem_write_data, io_dmem_read_data |
| WB | wb_enable, wb_addr, wb_data, debug_x0, debug_x5, debug_x6, debug_x7, debug_x10 |

预期每个有效执行周期（时钟沿前组合逻辑）：

| PC | inst | alu_out | DMem 字地址 | 写使能 | wb_data | 时钟沿后变化 |
|---|---|---|---|---|---|---|---|
| 0x00 | 00500293 | 5 | 1 | 0 | 5 | x5=5 |
| 0x04 | 00600313 | 6 | 1 | 0 | 6 | x6=6 |
| 0x08 | 00628533 | 0xb | 2 | 0 | 0xb | x10=0xb |
| 0x0c | 02a02023 | 0x20 | 8 | 1 | 0x20（未写回） | Mem[8]=0xb |
| 0x10 | 02002383 | 0x20 | 8 | 0 | 0xb | x7=0xb |

复位期间的信号不要计入五条指令。寄存器 Mem 未定义初始值，不能把仿真默认零当作复位保证。非访存指令的 dmem 地址仍由 ALU 驱动，但其读结果不参与写回。PC 最后为 0x14，测试停止。超出镜像的指令不作保证。

## 任务 1 / 任务 3

- `sbt "testOnly SingleIssue.MemorySpec"`：验证指令读取及数据内存写入/读取断言。
- `sbt test`：运行两组测试（全系统测试按指导书仅执行五周期、需核对波形，不等同于结果断言）。
- 内存按字编址，Core 负责右移两位；Memory 显式使用低 14 位索引，超范围地址不在实验支持范围内。
- 调试信号使用 dontTouch 保留；信号名称以实际生成的 VCD 为准。

## 验证状态

工程按实验报告代码重建，未获得课程原始 build.sbt。当前生成环境没有 SBT，未实际编译、仿真或生成 VCD；上述数据为理论预期。首次运行如遇工具版本或镜像路径问题，请保留完整报错。BEQ 为思考题，不加入本实验的 11 指令实现。
