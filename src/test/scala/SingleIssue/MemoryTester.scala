package SingleIssue

import chisel3._
import chisel3.testers._
import chisel3.util._
import chiseltest._
import chiseltest.simulator.VerilatorBackendAnnotation
import chiseltest.formal._
import org.scalatest.flatspec.AnyFlatSpec

class MemoryTester(mem: => Memory) extends BasicTester {
  val dut = Module(mem)
  val (cycle, done) = Counter(true.B, 4)

  dut.io.imem.addr := 0.U(32.W)
  dut.io.dmem.addr := 0.U(32.W)
  dut.io.dmem.write_data := 0.U(32.W)
  dut.io.dmem.write_enable := false.B

  switch(cycle) {
    is(0.U) {
      dut.io.imem.addr := 0.U
      assert(dut.io.imem.inst === 0x00000001.U,
        "IMem read failed at addr 0")
    }
    is(1.U) {
      dut.io.dmem.addr := 16.U
      dut.io.dmem.write_enable := true.B
      dut.io.dmem.write_data := 5.U
    }
    is(2.U) {
      dut.io.dmem.addr := 16.U
      dut.io.dmem.write_enable := false.B
      dut.io.dmem.write_data := 8.U
      assert(dut.io.dmem.read_data === 5.U,
        "DMem write/read failed at addr 16")
    }
  }

  when(done) {
    stop()
  }
}

class MemorySpec extends AnyFlatSpec
    with ChiselScalatestTester with Formal {
  "Memory" should "work correctly" in {
    test(new MemoryTester(new Memory("src/hex/mem.txt")))
      .withAnnotations(Seq(VerilatorBackendAnnotation, WriteVcdAnnotation)).runUntilStop()
  }
}
