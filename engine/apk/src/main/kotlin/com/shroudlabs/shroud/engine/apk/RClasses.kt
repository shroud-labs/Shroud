package com.shroudlabs.shroud.engine.apk

import java.io.File
import org.jetbrains.org.objectweb.asm.ClassWriter
import org.jetbrains.org.objectweb.asm.Opcodes

/** Resource ids from an `R.txt` (aapt2 `--output-text-symbols`, or the one in an AAR). type → name → value. */
class SymbolTable(val symbols: Map<String, Map<String, Symbol>>) {
    sealed interface Symbol {
        data class Single(val value: Int) : Symbol

        data class Array(val values: IntArray) : Symbol
    }

    /** The symbols of [names] (a library's own `R.txt`) with this table's final values. */
    fun restrictTo(names: SymbolTable): SymbolTable = SymbolTable(
        names.symbols.mapValues { (type, entries) ->
            val final = symbols[type].orEmpty()
            entries.keys.mapNotNull { name -> final[name]?.let { name to it } }.toMap()
        }.filterValues { it.isNotEmpty() },
    )

    companion object {
        fun parse(text: String): SymbolTable {
            val table = linkedMapOf<String, LinkedHashMap<String, Symbol>>()
            text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                val parts = line.split(' ', limit = 4)
                if (parts.size < 4) return@forEach
                val (kind, type, name, value) = parts
                val symbol = if (kind == "int[]") {
                    Symbol.Array(
                        value.trim().removePrefix("{").removeSuffix("}").split(',')
                            .map { it.trim() }.filter { it.isNotEmpty() }.map(::decode).toIntArray(),
                    )
                } else {
                    Symbol.Single(decode(value.trim()))
                }
                table.getOrPut(type) { linkedMapOf() }[name] = symbol
            }
            return SymbolTable(table)
        }

        private fun decode(value: String): Int =
            if (value.startsWith("0x")) java.lang.Long.parseLong(value.removePrefix("0x"), 16).toInt() else value.toInt()
    }
}

/**
 * Writes `R` (one nested class per resource type) and `BuildConfig` as class files, since there is
 * no Java compiler on the phone. Fields are `public static final`; ints carry a constant value so
 * kotlinc inlines them like aapt2's `R.java` would.
 */
object RClasses {
    fun writeR(table: SymbolTable, packageName: String, outDir: File) {
        val owner = packageName.replace('.', '/') + "/R"
        val types = table.symbols.keys.toList()
        val outer = writer()
        outer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER, owner, null, OBJECT, null)
        types.forEach { outer.visitInnerClass("$owner$$it", owner, it, NESTED) }
        constructor(outer)
        outer.visitEnd()
        save(outDir, owner, outer.toByteArray())
        for (type in types) {
            val name = "$owner$$type"
            val inner = writer()
            inner.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER, name, null, OBJECT, null)
            inner.visitInnerClass(name, owner, type, NESTED)
            val arrays = mutableListOf<Pair<String, IntArray>>()
            table.symbols.getValue(type).forEach { (field, symbol) ->
                when (symbol) {
                    is SymbolTable.Symbol.Single -> inner.visitField(STATIC_FINAL, field, "I", null, symbol.value).visitEnd()
                    is SymbolTable.Symbol.Array -> {
                        inner.visitField(STATIC_FINAL, field, "[I", null, null).visitEnd()
                        arrays += field to symbol.values
                    }
                }
            }
            if (arrays.isNotEmpty()) staticArrays(inner, name, arrays)
            constructor(inner)
            inner.visitEnd()
            save(outDir, name, inner.toByteArray())
        }
    }

    fun writeBuildConfig(packageName: String, applicationId: String, versionCode: Int, versionName: String, outDir: File) {
        val owner = packageName.replace('.', '/') + "/BuildConfig"
        val cw = writer()
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL or Opcodes.ACC_SUPER, owner, null, OBJECT, null)
        cw.visitField(STATIC_FINAL, "DEBUG", "Z", null, 0).visitEnd()
        cw.visitField(STATIC_FINAL, "APPLICATION_ID", "Ljava/lang/String;", null, applicationId).visitEnd()
        cw.visitField(STATIC_FINAL, "BUILD_TYPE", "Ljava/lang/String;", null, "release").visitEnd()
        cw.visitField(STATIC_FINAL, "VERSION_CODE", "I", null, versionCode).visitEnd()
        cw.visitField(STATIC_FINAL, "VERSION_NAME", "Ljava/lang/String;", null, versionName).visitEnd()
        constructor(cw)
        cw.visitEnd()
        save(outDir, owner, cw.toByteArray())
    }

    private fun staticArrays(cw: ClassWriter, owner: String, arrays: List<Pair<String, IntArray>>) {
        val mv = cw.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null)
        mv.visitCode()
        for ((field, values) in arrays) {
            mv.visitLdcInsn(values.size)
            mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_INT)
            values.forEachIndexed { i, value ->
                mv.visitInsn(Opcodes.DUP)
                mv.visitLdcInsn(i)
                mv.visitLdcInsn(value)
                mv.visitInsn(Opcodes.IASTORE)
            }
            mv.visitFieldInsn(Opcodes.PUTSTATIC, owner, field, "[I")
        }
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
    }

    private fun constructor(cw: ClassWriter) {
        val mv = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null)
        mv.visitCode()
        mv.visitVarInsn(Opcodes.ALOAD, 0)
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, OBJECT, "<init>", "()V", false)
        mv.visitInsn(Opcodes.RETURN)
        mv.visitMaxs(0, 0)
        mv.visitEnd()
    }

    private fun writer() = ClassWriter(ClassWriter.COMPUTE_MAXS)

    private fun save(outDir: File, internalName: String, bytes: ByteArray) {
        File(outDir, "$internalName.class").apply { parentFile?.mkdirs() }.writeBytes(bytes)
    }

    private const val OBJECT = "java/lang/Object"
    private const val STATIC_FINAL = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL
    private const val NESTED = Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL
}
