package kakacat.android.helper.gradle

import org.objectweb.asm.Opcodes.*
import org.objectweb.asm.tree.MethodNode
import kotlin.test.Test
import kotlin.test.assertEquals

class ConstructedOnStackTest {
    private val view = "app/MyView"

    private fun analyze(name: String = "m", body: MethodNode.() -> Unit): Set<Int> {
        val m = MethodNode(ASM9, 0, name, "()V", null, null)
        m.body()
        m.visitInsn(RETURN)
        m.visitMaxs(6, 2)
        return constructedOnStack("app/Host", m) { it == view }
    }

    private fun MethodNode.init(owner: String, desc: String = "()V") =
        visitMethodInsn(INVOKESPECIAL, owner, "<init>", desc, false)

    @Test
    fun `javac style new is recorded`() = assertEquals(setOf(0), analyze {
        visitTypeInsn(NEW, view); visitInsn(DUP); visitInsn(ICONST_0); init(view, "(I)V")
        visitVarInsn(ASTORE, 1)
    })

    @Test
    fun `reference stored before init is skipped`() = assertEquals(emptySet(), analyze {
        visitTypeInsn(NEW, view); visitInsn(DUP); visitVarInsn(ASTORE, 1); init(view)
    })

    @Test
    fun `another value left on the stack is not mistaken for the view`() = assertEquals(emptySet(), analyze {
        visitVarInsn(ALOAD, 0)
        visitTypeInsn(NEW, view); visitInsn(DUP); visitVarInsn(ASTORE, 1); init(view)
        visitInsn(POP)
    })

    @Test
    fun `super call is skipped and nested new keeps its index`() = assertEquals(setOf(2), analyze("<init>") {
        visitVarInsn(ALOAD, 0); init(view)
        visitTypeInsn(NEW, view); visitInsn(DUP)
        visitTypeInsn(NEW, "app/Arg"); visitInsn(DUP); init("app/Arg")
        init(view, "(Lapp/Arg;)V")
        visitInsn(POP)
    })
}
