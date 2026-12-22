package kakacat.android.helper.gradle

import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import org.objectweb.asm.tree.AbstractInsnNode
import org.objectweb.asm.tree.MethodInsnNode
import org.objectweb.asm.tree.MethodNode
import org.objectweb.asm.tree.TypeInsnNode
import org.objectweb.asm.tree.analysis.Analyzer
import org.objectweb.asm.tree.analysis.AnalyzerException
import org.objectweb.asm.tree.analysis.SourceInterpreter
import org.objectweb.asm.tree.analysis.SourceValue

/**
 * 找出方法里哪些 `new Xxx(...)` 在构造函数返回后，**栈顶确实还剩一份新对象的引用**。
 * 只有这些位置才能直接 DUP 出来交给 Hooks。返回的是第几条 `<init>` 调用（从 0 数）。
 *
 * 不能看见 NEW 就认定栈顶有引用：javac / kotlinc 总是 `NEW, DUP, <args>, <init>`，但 R8
 * 优化过的 AAR 会在 `<init>` 之前就把引用存进局部变量（`NEW, DUP, ASTORE, <args>, <init>`），
 * 构造完栈是空的，硬插 DUP 会栈下溢，AGP 重算 frame 时直接让整个构建失败
 * （Unity 6 的 UnityPlayer.initialize 就是这样）。
 */
internal fun constructedOnStack(owner: String, method: MethodNode, wanted: (String) -> Boolean): Set<Int> {
    val inits = method.instructions.filter { it.opcode == Opcodes.INVOKESPECIAL && (it as MethodInsnNode).name == "<init>" }
    // 数据流分析不便宜，绝大多数方法不创建 View，先挡掉
    if (method.instructions.none { it.opcode == Opcodes.NEW && wanted((it as TypeInsnNode).desc) }) return emptySet()

    val frames = try {
        Analyzer(OriginInterpreter()).analyze(owner, method)
    } catch (e: AnalyzerException) {
        return emptySet() // 分析不了就不记录创建位置，不能让构建失败
    }
    return inits.indices.filterTo(HashSet()) { i ->
        val init = inits[i] as MethodInsnNode
        val frame = frames[method.instructions.indexOf(init)] ?: return@filterTo false // 不可达代码
        val receiver = frame.stackSize - 1 - Type.getArgumentCount(init.desc)
        if (receiver < 1) return@filterTo false
        val origin = frame.getStack(receiver).insns.singleOrNull()
        // 构造函数里的 super(...) / this(...) 的 receiver 不来自 NEW，在这里排除
        origin?.opcode == Opcodes.NEW && wanted(init.owner) &&
            frame.getStack(receiver - 1).insns.singleOrNull() === origin
    }
}

/** DUP / ALOAD / ASTORE 之类的复制不算新来源，这样每个值都能追溯到产生它的那条 NEW。 */
private class OriginInterpreter : SourceInterpreter(Opcodes.ASM9) {
    override fun copyOperation(insn: AbstractInsnNode, value: SourceValue): SourceValue = value
}
