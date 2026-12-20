package com.anahi.app

import com.anahi.app.data.Catalog
import java.io.File

/** Carga los catálogos compartidos directamente desde /shared (los mismos que usa el servidor). */
object TestCatalog {
    val catalog: Catalog by lazy {
        val dir = listOf("../../shared", "../shared", "shared").map(::File).first { File(it, "exercises.json").exists() }
        Catalog.parse(File(dir, "exercises.json").readText(), File(dir, "foods.json").readText(), File(dir, "motions.json").readText())
    }
}
