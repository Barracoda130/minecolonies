package simagent;

import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.ClassVisitor;
import jdk.internal.org.objectweb.asm.ClassWriter;
import jdk.internal.org.objectweb.asm.MethodVisitor;
import jdk.internal.org.objectweb.asm.Opcodes;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.security.ProtectionDomain;

/** Redirects unseeded randomness, the real clock and background loading to {@link SimHooks}. */
public final class Agent
{
    private static final String HOOKS = "simagent/SimHooks";
    private static final String SUPPORT = "net/minecraft/world/level/levelgen/RandomSupport";
    private static final String[] PREFIXES = {"com/minecolonies/", "com/ldtteam/", "net/minecraft/", "net/neoforged/neoforge/"};
    private static final byte[][] MARKERS = {
        "java/util/Random".getBytes(StandardCharsets.ISO_8859_1), "currentTimeMillis".getBytes(StandardCharsets.ISO_8859_1),
        "randomUUID".getBytes(StandardCharsets.ISO_8859_1), "supplyAsync".getBytes(StandardCharsets.ISO_8859_1),
        "shuffle".getBytes(StandardCharsets.ISO_8859_1), "generateUniqueSeed".getBytes(StandardCharsets.ISO_8859_1),
        "java/lang/Math".getBytes(StandardCharsets.ISO_8859_1), "ThreadLocalRandom".getBytes(StandardCharsets.ISO_8859_1)};

    public static void premain(final String args, final Instrumentation instrumentation)
    {
        instrumentation.addTransformer(new ClassFileTransformer()
        {
            @Override
            public byte[] transform(final Module module, final ClassLoader loader, final String name, final Class<?> redefined, final ProtectionDomain domain, final byte[] bytes)
            {
                if (name == null || !matches(name, bytes))
                {
                    return null;
                }
                try
                {
                    return rewrite(name, bytes);
                }
                catch (final Throwable t)
                {
                    // A silent failure would leave the run random without anyone noticing.
                    System.err.println("SIM-AGENT FAILED on " + name + ": " + t);
                    return null;
                }
            }
        });
        System.out.println("SIM-AGENT active, seed " + Long.getLong("sim.seed", 1L));
    }

    private static boolean matches(final String name, final byte[] bytes)
    {
        for (final String prefix : PREFIXES)
        {
            if (name.startsWith(prefix))
            {
                for (final byte[] marker : MARKERS)
                {
                    if (contains(bytes, marker))
                    {
                        return true;
                    }
                }
                return false;
            }
        }
        return false;
    }

    private static boolean contains(final byte[] data, final byte[] marker)
    {
        outer:
        for (int i = 0; i <= data.length - marker.length; i++)
        {
            for (int j = 0; j < marker.length; j++)
            {
                if (data[i + j] != marker[j])
                {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    private static byte[] rewrite(final String owner, final byte[] bytes)
    {
        final boolean modCode = owner.startsWith("com/");
        final ClassReader reader = new ClassReader(bytes);
        final ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer)
        {
            @Override
            public MethodVisitor visitMethod(final int access, final String method, final String desc, final String signature, final String[] exceptions)
            {
                final MethodVisitor parent = super.visitMethod(access, method, desc, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, parent)
                {
                    private int index = 0;

                    @Override
                    public void visitMethodInsn(final int opcode, final String target, final String call, final String callDesc, final boolean isInterface)
                    {
                        if (target.equals("java/util/Random") && call.equals("<init>") && callDesc.equals("()V"))
                        {
                            super.visitLdcInsn(owner + "." + method + "#" + index++);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "seed", "(Ljava/lang/String;)J", false);
                            super.visitMethodInsn(opcode, target, call, "(J)V", isInterface);
                        }
                        else if (target.equals(SUPPORT) && call.equals("generateUniqueSeed"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "minecraftSeed", callDesc, false);
                        }
                        else if (target.equals("java/util/UUID") && call.equals("randomUUID"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "uuid", callDesc, false);
                        }
                        else if (target.equals("java/util/Collections") && call.equals("shuffle") && callDesc.equals("(Ljava/util/List;)V"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "shuffle", callDesc, false);
                        }
                        else if (target.equals("java/lang/Math") && call.equals("random"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "random", callDesc, false);
                        }
                        else if (target.equals("java/util/concurrent/ThreadLocalRandom") && call.equals("nextInt") && callDesc.equals("(I)I"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "nextInt", "(Ljava/util/concurrent/ThreadLocalRandom;I)I", false);
                        }
                        else if (target.equals("io/netty/util/internal/ThreadLocalRandom") && call.equals("nextLong") && callDesc.equals("()J"))
                        {
                            super.visitInsn(Opcodes.POP);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "minecraftSeed", "()J", false);
                        }
                        else if (modCode && target.equals("java/lang/System") && call.equals("currentTimeMillis"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "millis", callDesc, false);
                        }
                        else if (modCode && target.equals("java/util/concurrent/CompletableFuture") && call.equals("supplyAsync"))
                        {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "supplyAsync", callDesc, false);
                        }
                        else
                        {
                            super.visitMethodInsn(opcode, target, call, callDesc, isInterface);
                        }
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
