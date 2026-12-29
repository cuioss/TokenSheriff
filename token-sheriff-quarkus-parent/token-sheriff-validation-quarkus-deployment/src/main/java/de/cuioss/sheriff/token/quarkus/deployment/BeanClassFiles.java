/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.quarkus.deployment;

import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.reflect.AccessFlag;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Reads the class files of a bean class and of its supertypes, and lists the methods whose code the bean
 * can run: every method of the bean class, and every method of a superclass or an interface the bean does
 * not override.
 * <p>
 * A method of a supertype counts as overridden when a type nearer to the bean declares a method of the same
 * name and descriptor that is neither private nor static; for a default method, a method of a class of the
 * bean counts too, since a class wins over an interface. A method that is visible in its package only is
 * overridden only from within that package. An overridden method is listed all the same when a method of
 * the bean or of a supertype calls a method of that name and descriptor with {@code invokespecial}, as
 * {@code super.sub()} does: the override then runs it after all. Whose {@code super} the call names is not
 * followed, so that a call too many is listed and none too few.
 * <p>
 * The methods of a class whose class file cannot be read, as that of a class another extension generates, are
 * not listed. Its supertypes are taken from the index and read all the same; only where the class is in no
 * index either does the search end on that branch. Such a class is taken to override nothing, although the
 * index knows its methods: whether its override calls the overridden method as {@code super} is in the class
 * file alone, so the method of the supertype stays listed, which errs on the side of a refusal.
 * <p>
 * A private and a static method of a supertype are listed although no instance dispatches to them: the other
 * methods of that type can call them. A static method of an interface is listed for every bean that
 * implements the interface, which errs on the side of a refusal.
 * <p>
 * The class is public for the reason {@link BearerAuthEnforcement} is.
 *
 * @since 1.0
 */
public final class BeanClassFiles {

    private static final DotName OBJECT = DotName.createSimple(Object.class.getName());

    private static final String CONSTRUCTOR = "<init>";

    private final Function<DotName, byte[]> classBytes;

    private final IndexView index;

    private final Map<DotName, Optional<ClassModel>> parsed = new HashMap<>();

    /**
     * A type of the hierarchy of a bean.
     *
     * @param model      its class file, empty where it cannot be read
     * @param supertypes its superclass and its interfaces, from the class file or else from the index
     */
    private record Node(Optional<ClassModel> model, List<DotName> supertypes) {

        List<MethodModel> methods() {
            return model.map(ClassModel::methods).orElse(List.of());
        }

        boolean isInterface() {
            return model.isPresent() && model.get().flags().has(AccessFlag.INTERFACE);
        }
    }

    /**
     * A method a bean can run.
     *
     * @param declaringClass the class or interface that declares it
     * @param method         the method, with its code
     */
    public record RunMethod(DotName declaringClass, MethodModel method) {
    }

    /**
     * @param classBytes gives the class file of a class, empty where there is none to read
     * @param index      gives the supertypes of a class whose class file cannot be read
     */
    public BeanClassFiles(Function<DotName, byte[]> classBytes, IndexView index) {
        this.classBytes = classBytes;
        this.index = index;
    }

    /**
     * @param beanClass the class of a bean
     * @return the methods whose code the bean can run, those of the bean class first
     */
    public List<RunMethod> methodsRunBy(DotName beanClass) {
        Map<DotName, Node> hierarchy = hierarchy(beanClass);
        Set<String> calledAsSuper = calledAsSuper(hierarchy);
        List<RunMethod> run = new ArrayList<>();
        hierarchy.forEach((type, node) -> {
            for (MethodModel method : node.methods()) {
                if (type.equals(beanClass) || calledAsSuper.contains(key(method))
                        || !isOverridden(type, method, hierarchy)) {
                    run.add(new RunMethod(type, method));
                }
            }
        });
        return run;
    }

    /** The bean class and its supertypes that a class file or the index knows, the nearest first. */
    private Map<DotName, Node> hierarchy(DotName beanClass) {
        Map<DotName, Node> hierarchy = new LinkedHashMap<>();
        Deque<DotName> pending = new ArrayDeque<>(List.of(beanClass));
        while (!pending.isEmpty()) {
            DotName current = pending.poll();
            Optional<Node> node = hierarchy.containsKey(current) ? Optional.empty() : node(current);
            if (node.isPresent()) {
                hierarchy.put(current, node.get());
                pending.addAll(node.get().supertypes());
            }
        }
        return hierarchy;
    }

    private Optional<Node> node(DotName name) {
        if (OBJECT.equals(name)) {
            return Optional.empty();
        }
        Optional<ClassModel> model = parsed.computeIfAbsent(name, type -> {
            byte[] bytes = classBytes.apply(type);
            return bytes.length == 0 ? Optional.empty() : Optional.of(ClassFile.of().parse(bytes));
        });
        if (model.isPresent()) {
            return Optional.of(new Node(model, supertypes(model.get())));
        }
        ClassInfo indexed = index.getClassByName(name);
        if (indexed == null) {
            return Optional.empty();
        }
        List<DotName> supertypes = new ArrayList<>(indexed.interfaceNames());
        if (indexed.superName() != null) {
            supertypes.add(indexed.superName());
        }
        return Optional.of(new Node(model, supertypes));
    }

    private static List<DotName> supertypes(ClassModel model) {
        List<DotName> supertypes = new ArrayList<>();
        model.superclass().map(BeanClassFiles::name).ifPresent(supertypes::add);
        model.interfaces().stream().map(BeanClassFiles::name).forEach(supertypes::add);
        return supertypes;
    }

    private static DotName name(ClassEntry entry) {
        return DotName.createSimple(entry.asInternalName().replace('/', '.'));
    }

    private static String key(MethodModel method) {
        return method.methodName().stringValue() + method.methodType().stringValue();
    }

    /** The name and descriptor of every method that some method of the hierarchy calls as {@code super}. */
    private static Set<String> calledAsSuper(Map<DotName, Node> hierarchy) {
        Set<String> called = new HashSet<>();
        for (Node node : hierarchy.values()) {
            for (MethodModel method : node.methods()) {
                method.code().ifPresent(code -> code.forEach(element -> {
                    if (element instanceof InvokeInstruction invoke && invoke.opcode() == Opcode.INVOKESPECIAL
                            && !invoke.name().equalsString(CONSTRUCTOR)) {
                        called.add(invoke.name().stringValue() + invoke.type().stringValue());
                    }
                }));
            }
        }
        return called;
    }

    private static boolean isOverridden(DotName type, MethodModel method, Map<DotName, Node> hierarchy) {
        if (!isVirtual(method)) {
            return false;
        }
        boolean declaredByInterface = hierarchy.get(type).isInterface();
        boolean packageVisible = !method.flags().has(AccessFlag.PUBLIC) && !method.flags().has(AccessFlag.PROTECTED);
        String wanted = key(method);
        for (Map.Entry<DotName, Node> other : hierarchy.entrySet()) {
            DotName candidate = other.getKey();
            boolean nearer = isSubtype(candidate, type, hierarchy)
                    || declaredByInterface && other.getValue().model().isPresent()
                    && !other.getValue().isInterface();
            boolean reaches = !packageVisible || Objects.equals(candidate.packagePrefix(), type.packagePrefix());
            if (!candidate.equals(type) && nearer && reaches && other.getValue().methods().stream()
                    .anyMatch(declared -> isVirtual(declared) && key(declared).equals(wanted))) {
                return true;
            }
        }
        return false;
    }

    /** A method an instance dispatches to: no constructor, no initializer, neither private nor static. */
    private static boolean isVirtual(MethodModel method) {
        return !method.methodName().stringValue().startsWith("<") && !method.flags().has(AccessFlag.PRIVATE)
                && !method.flags().has(AccessFlag.STATIC);
    }

    private static boolean isSubtype(DotName type, DotName supertype, Map<DotName, Node> hierarchy) {
        Deque<DotName> pending = new ArrayDeque<>(List.of(type));
        Set<DotName> visited = new HashSet<>();
        while (!pending.isEmpty()) {
            DotName current = pending.poll();
            Node node = visited.add(current) ? hierarchy.get(current) : null;
            if (node != null) {
                if (node.supertypes().contains(supertype)) {
                    return true;
                }
                pending.addAll(node.supertypes());
            }
        }
        return false;
    }
}
