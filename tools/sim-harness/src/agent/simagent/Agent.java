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
    private static final String KEY = "net/minecraft/resources/ResourceKey";
    private static final String LOCATION = "net/minecraft/resources/ResourceLocation";
    /** Use the default hash of Java, which varies between launches and with it the order of hash maps, such as the food in a rack. */
    private static final java.util.Set<String> UNSTABLE_HASH = java.util.Set.of("net/minecraft/world/item/Item", "net/minecraft/world/level/block/Block",
        "net/minecraft/world/entity/EntityType");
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
        if (UNSTABLE_HASH.contains(name) || name.equals(KEY))
        {
            return true;
        }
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
            private String superName;

            @Override
            public void visit(final int version, final int access, final String name, final String signature, final String parent, final String[] interfaces)
            {
                superName = parent;
                super.visit(version, access, name, signature, parent, interfaces);
            }

            @Override
            public void visitEnd()
            {
                if (UNSTABLE_HASH.contains(owner))
                {
                    super.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_SYNTHETIC, "simHash", "I", null, null).visitEnd();
                    final MethodVisitor hash = super.visitMethod(Opcodes.ACC_PUBLIC, "hashCode", "()I", null, null);
                    hash.visitCode();
                    hash.visitVarInsn(Opcodes.ALOAD, 0);
                    hash.visitFieldInsn(Opcodes.GETFIELD, owner, "simHash", "I");
                    hash.visitInsn(Opcodes.IRETURN);
                    hash.visitMaxs(0, 0);
                    hash.visitEnd();
                }
                else if (owner.equals(KEY))
                {
                    final MethodVisitor hash = super.visitMethod(Opcodes.ACC_PUBLIC, "hashCode", "()I", null, null);
                    hash.visitCode();
                    hash.visitVarInsn(Opcodes.ALOAD, 0);
                    hash.visitFieldInsn(Opcodes.GETFIELD, KEY, "registryName", "L" + LOCATION + ";");
                    hash.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LOCATION, "hashCode", "()I", false);
                    hash.visitIntInsn(Opcodes.BIPUSH, 31);
                    hash.visitInsn(Opcodes.IMUL);
                    hash.visitVarInsn(Opcodes.ALOAD, 0);
                    hash.visitFieldInsn(Opcodes.GETFIELD, KEY, "location", "L" + LOCATION + ";");
                    hash.visitMethodInsn(Opcodes.INVOKEVIRTUAL, LOCATION, "hashCode", "()I", false);
                    hash.visitInsn(Opcodes.IADD);
                    hash.visitInsn(Opcodes.IRETURN);
                    hash.visitMaxs(0, 0);
                    hash.visitEnd();
                }
                super.visitEnd();
            }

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
                            if (method.equals("<init>") && call.equals("<init>") && target.equals(superName) && UNSTABLE_HASH.contains(owner))
                            {
                                super.visitVarInsn(Opcodes.ALOAD, 0);
                                super.visitLdcInsn(owner);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "ordinalHash", "(Ljava/lang/String;)I", false);
                                super.visitFieldInsn(Opcodes.PUTFIELD, owner, "simHash", "I");
                            }
                        }
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
