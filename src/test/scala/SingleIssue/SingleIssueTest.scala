package SingleIssue

import chisel3._
import chiseltest._
import chiseltest.simulator.VerilatorBackendAnnotation
import org.scalatest.flatspec.AnyFlatSpec

class SingleIssueTest extends AnyFlatSpec with ChiselScalatestTester {
  "SingleIssue" should "pass" in {
    test(new Top("src/hex/memory.txt")).withAnnotations(Seq(VerilatorBackendAnnotation, WriteVcdAnnotation)) { c =>
      c.clock.step(5)
    }
  }
}
