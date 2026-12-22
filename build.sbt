ThisBuild / scalaVersion := "2.13.12"
ThisBuild / version := "0.1.0"
name := "rrisc-v-dualissue"
val chiselVersion = "3.6.1"
libraryDependencies ++= Seq(
  "edu.berkeley.cs" %% "chisel3" % chiselVersion,
  "edu.berkeley.cs" %% "chiseltest" % "0.6.2" % Test
)
addCompilerPlugin("edu.berkeley.cs" % "chisel3-plugin" % chiselVersion cross CrossVersion.full)
scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked", "-language:reflectiveCalls")
Test / parallelExecution := false
