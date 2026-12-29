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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import io.quarkus.arc.processor.BeanInfo;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.interceptor.Interceptor;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;

import java.lang.classfile.CodeElement;
import java.lang.classfile.Instruction;
import java.lang.classfile.MethodModel;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Finds the {@link BearerAuth} annotations of an application that no interceptor would ever run for, so that
 * the build can refuse them instead of leaving an endpoint open to every caller.
 * <p>
 * ArC runs the interceptor of the extension only for a method that carries the binding in the bean: on the
 * method that runs, or on the bean class. {@code @BearerAuth} is not {@code @Inherited}. Booted applications
 * ({@code BearerAuthEnforcedPlacementBootTest}, {@code BearerAuthUnenforcedPlacementRefusalBootTest}) show
 * which placements that leaves without a check:
 * <ul>
 *   <li>the abstract method of an interface, for the method of the bean that implements it;</li>
 *   <li>a base class, at class level, for the methods of a bean subclass;</li>
 *   <li>a base method, for a bean that overrides it;</li>
 *   <li>a private method, where {@code quarkus.arc.fail-on-intercepted-private-method=false} lets the build
 *       pass, and a callback of the life cycle;</li>
 *   <li>a class that is no bean, and an instance a method creates with {@code new} and can return, as the
 *       locator of a JAX-RS sub-resource does: a method of the bean class, or one the bean inherits from a
 *       superclass or as the default method of an interface.</li>
 * </ul>
 * Enforced, and left alone, are the method of the bean class itself, a method the bean inherits without
 * overriding it, the default method of an interface (unless a superclass of the bean declares a private
 * method of its name and parameters, beside which ArC does not intercept it), a static method, and each of
 * the placements above when
 * the bean repeats the annotation with at least the same requirements, at the method that runs or at its
 * class.
 * <p>
 * Which method of a bean runs is decided by one rule, {@link BeanMethodSignatures}: two methods of one
 * signature in the bean are one method, and the one nearer to the bean runs. A generic method that a bridge
 * method of a subtype stands for has the signature of its override there. So {@code create(User)} of a bean
 * that extends {@code Crud<User>} is the method that runs for {@code create(T)}, and the generic declaration
 * is no second method. The bridge method the compiler adds is left out where it stands beside the annotated
 * method it calls, here as in ArC: it carries a copy of the annotations of that method. A private method is
 * nobody's override and never the method that runs for another one.
 * <p>
 * What is intercepted is not derived here. It is read from the beans ArC registered, after it has resolved
 * their interceptors.
 * <p>
 * The class is public because Quarkus loads the processor and this class with different class loaders in
 * development mode, where a package-private class cannot be reached.
 *
 * @since 1.0
 */
public final class BearerAuthEnforcement {

    private static final DotName BEARER_AUTH = DotName.createSimple(BearerAuth.class.getName());

    private static final DotName INTERCEPTOR = DotName.createSimple(Interceptor.class.getName());

    private static final DotName OBJECT = DotName.createSimple(Object.class.getName());

    private static final List<DotName> LIFECYCLE_CALLBACKS = List.of(
            DotName.createSimple(PostConstruct.class.getName()), DotName.createSimple(PreDestroy.class.getName()));

    static final List<String> REQUIREMENT_MEMBERS = List.of("requiredScopes", "requiredRoles",
            "requiredGroups");

    private static final String METHOD = "method ";

    /**
     * Methods of {@code Object} a class may override. One without any annotation is no operation a caller
     * reaches. One that carries an annotation, at the method that runs or at a declaration of that method in
     * a superclass or an interface, as a resource method does, is checked like every other.
     */
    private static final Set<String> OBJECT_METHODS = Set.of("toString()", "hashCode()", "equals(java.lang.Object)",
            "clone()", "finalize()");

    private static final String BEARER_AUTH_ON = "@BearerAuth on ";

    private static final String NEVER_NEW = " An instance created with new, for example the JAX-RS sub-resource a"
            + " locator returns, is never intercepted.";

    private final IndexView index;

    /** For each bean class ArC keeps: the methods it runs the interceptor of a {@code @BearerAuth} binding for. */
    private final Map<DotName, Set<String>> interceptedByBeanClass;

    /** The classes of all class-based beans, those ArC removed as unused included. */
    private final Set<DotName> beanClasses;

    /** The concrete classes that declare or inherit an annotation, each with the place of one. */
    private final Map<DotName, String> annotatedClasses = new TreeMap<>();

    private final Set<String> violations = new TreeSet<>();

    private final BeanMethodSignatures signatures;

    /** For each bean class: the methods a class-level binding applies to, by their signature in the bean. */
    private final Map<DotName, Map<String, MethodInfo>> businessMethodsByBeanClass = new HashMap<>();

    private BearerAuthEnforcement(IndexView index, Map<DotName, Set<String>> interceptedByBeanClass,
            Set<DotName> beanClasses, BeanMethodSignatures signatures) {
        this.index = index;
        this.interceptedByBeanClass = interceptedByBeanClass;
        this.beanClasses = beanClasses;
        this.signatures = signatures;
    }

    /**
     * Reads the beans of the validation phase and lists the annotations that are not enforced.
     *
     * @param index   the index the annotations are read from
     * @param beans   the class-based beans ArC keeps, with their interceptors resolved
     * @param removed the class-based beans ArC removed as unused; they count as beans and run no method
     * @param classBytes gives the class file of a class, empty where there is none to read
     * @return one message per annotation and bean, sorted and each once; empty when every annotation is enforced
     */
    public static List<String> findUnenforced(IndexView index, Collection<BeanInfo> beans,
            Collection<BeanInfo> removed, Function<DotName, byte[]> classBytes) {
        BeanMethodSignatures signatures = new BeanMethodSignatures(index);
        Map<DotName, Set<String>> intercepted = new HashMap<>();
        Set<DotName> beanClasses = new HashSet<>();
        for (BeanInfo bean : beans) {
            beanClasses.add(bean.getBeanClass());
            ClassInfo beanClass = index.getClassByName(bean.getBeanClass());
            Set<String> ofBean = intercepted.computeIfAbsent(bean.getBeanClass(), _ -> new HashSet<>());
            bean.getInterceptedMethodsBindings().forEach((method, bindings) -> {
                if (bindings.stream().anyMatch(binding -> BEARER_AUTH.equals(binding.name()))) {
                    ofBean.add(beanClass == null ? BeanMethodSignatures.declared(method)
                            : signatures.of(beanClass, method));
                }
            });
        }
        removed.forEach(bean -> beanClasses.add(bean.getBeanClass()));
        return findUnenforced(index, intercepted, beanClasses, classBytes, signatures);
    }

    /**
     * Lists the annotations that are not enforced, from what ArC intercepts.
     *
     * @param index                  the index the annotations are read from
     * @param interceptedByBeanClass for each bean class ArC keeps, the signatures
     *                               ({@link BeanMethodSignatures#of}) of the methods it runs a
     *                               {@code @BearerAuth} interceptor for
     * @param beanClasses            the classes of all class-based beans
     * @param classBytes             gives the class file of a class, empty where there is none to read
     * @return one message per annotation and bean, sorted and each once
     */
    static List<String> findUnenforced(IndexView index, Map<DotName, Set<String>> interceptedByBeanClass,
            Set<DotName> beanClasses, Function<DotName, byte[]> classBytes) {
        return findUnenforced(index, interceptedByBeanClass, beanClasses, classBytes,
                new BeanMethodSignatures(index));
    }

    private static List<String> findUnenforced(IndexView index, Map<DotName, Set<String>> interceptedByBeanClass,
            Set<DotName> beanClasses, Function<DotName, byte[]> classBytes, BeanMethodSignatures signatures) {
        BearerAuthEnforcement check = new BearerAuthEnforcement(index, interceptedByBeanClass, beanClasses,
                signatures);
        for (AnnotationInstance bearerAuth : index.getAnnotations(BEARER_AUTH)) {
            AnnotationTarget target = bearerAuth.target();
            if (target.kind() == AnnotationTarget.Kind.METHOD) {
                if (!isBridgeOfAnnotatedMethod(target.asMethod())) {
                    check.checkMethodLevel(bearerAuth, target.asMethod());
                }
            } else if (target.kind() == AnnotationTarget.Kind.CLASS
                    && target.asClass().declaredAnnotation(INTERCEPTOR) == null) {
                check.checkClassLevel(bearerAuth, target.asClass());
            }
        }
        check.refuseInstancesCreatedByBeans(new BeanClassFiles(classBytes, index));
        return new ArrayList<>(check.violations);
    }

    /**
     * A bridge method beside a method of its name and parameter count that carries the annotation itself: the
     * compiler copied the annotation to the bridge method, which calls that method, and that method is
     * checked. Every other synthetic method is checked like a method the author wrote: ArC intercepts none.
     */
    private static boolean isBridgeOfAnnotatedMethod(MethodInfo method) {
        return method.isBridge() && method.declaringClass().methods().stream()
                .anyMatch(other -> !other.isSynthetic() && other.name().equals(method.name())
                        && other.parametersCount() == method.parametersCount()
                        && other.hasDeclaredAnnotation(BEARER_AUTH));
    }

    private void checkMethodLevel(AnnotationInstance bearerAuth, MethodInfo method) {
        String place = METHOD + describe(method);
        if (Modifier.isStatic(method.flags())) {
            if (Modifier.isPrivate(method.flags())) {
                violations.add(BEARER_AUTH_ON + place + " is never enforced: a private static method is not"
                        + " intercepted. Give the method another visibility, or declare @BearerAuth on the"
                        + " bean method that calls it.");
            }
            return;
        }
        ClassInfo declaring = method.declaringClass();
        refuseClassesThatAreNoBean(declaring, place);
        boolean privateMethod = Modifier.isPrivate(method.flags());
        for (ClassInfo beanClass : keptBeanClasses(declaring)) {
            // A private method is never the one a signature of the bean stands for: a method of that
            // name in a subclass is another method and does not guard this one
            if (privateMethod || !isIntercepted(beanClass, method)) {
                violations.add(BEARER_AUTH_ON + place + " is not enforced in bean class "
                        + beanClass.name() + ": " + whyNotIntercepted(method, beanClass)
                        + " Repeat @BearerAuth with the same requirements on the method that runs in "
                        + beanClass.name() + ", or declare it on that class.");
            } else {
                runMethod(beanClass, method).filter(run -> !run.equals(method))
                        .ifPresent(run -> refuseFewerRequirements(bearerAuth, place, beanClass, run));
            }
        }
    }

    private void checkClassLevel(AnnotationInstance bearerAuth, ClassInfo annotated) {
        String place = "class " + annotated.name();
        refuseClassesThatAreNoBean(annotated, place);
        for (ClassInfo beanClass : keptBeanClasses(annotated)) {
            boolean annotatedItself = beanClass.name().equals(annotated.name());
            for (MethodInfo run : businessMethods(beanClass).values()) {
                if (!isIntercepted(beanClass, run)) {
                    violations.add(BEARER_AUTH_ON + place + " is not enforced in bean class " + beanClass.name()
                            + (annotatedItself ? ": the container does not intercept the method " + run.name()
                            + " of that bean, so it runs without the check. " + howToIntercept(beanClass, run)
                            : ": the annotation is not inherited, and the method " + run.name()
                            + " of that bean runs without it. Repeat @BearerAuth with the same"
                            + " requirements on the class " + beanClass.name() + "."));
                    break;
                }
                if (!annotatedItself) {
                    refuseFewerRequirements(bearerAuth, place, beanClass, run);
                }
            }
        }
    }

    /**
     * A concrete class that declares or inherits the annotation and is no bean: nothing intercepts an instance
     * of it, whoever creates it. A class that is vetoed, by {@code @Vetoed} on itself or on its package, is
     * left alone: its author took it from the container, and {@link #refuseInstancesCreatedByBeans} still sees
     * the bean that hands out an instance of it.
     */
    private void refuseClassesThatAreNoBean(ClassInfo declaring, String place) {
        Collection<ClassInfo> subtypes = declaring.isInterface()
                ? index.getAllKnownImplementors(declaring.name())
                : index.getAllKnownSubclasses(declaring.name());
        List<ClassInfo> classes = new ArrayList<>(subtypes);
        classes.add(declaring);
        for (ClassInfo candidate : classes) {
            if (candidate.isInterface() || Modifier.isAbstract(candidate.flags())) {
                continue;
            }
            annotatedClasses.putIfAbsent(candidate.name(), place);
            if (!beanClasses.contains(candidate.name())
                    && TokenSheriffProcessor.isBeanClassCandidate(index, candidate)) {
                violations.add(BEARER_AUTH_ON + place + " is never enforced for class " + candidate.name()
                        + ": that class is no CDI bean, so no interceptor runs for an instance of it. Give the"
                        + " class a scope annotation and take the instance from the container." + NEVER_NEW);
            }
        }
    }

    /**
     * A method that creates an annotated class with {@code new} and can return it, as the locator of a
     * JAX-RS sub-resource and a producer method do: the container did not create that instance, so no
     * interceptor runs for it, also when the class is a bean. RESTEasy can register a class with
     * resource methods as a bean on its own, so the missing bean alone does not always show this case.
     * <p>
     * Read are the methods a bean can run ({@link BeanClassFiles}): those of its class, and those it
     * inherits from a superclass or an interface and does not override, or overrides and calls. Not seen is
     * an instance that is created elsewhere and handed on: in a constructor, in a field initializer or by a
     * class that is no bean. Not seen either is one that is returned inside another object or created through
     * a constructor reference, nor the methods of a class whose class file cannot be read.
     */
    private void refuseInstancesCreatedByBeans(BeanClassFiles classFiles) {
        if (annotatedClasses.isEmpty()) {
            return;
        }
        for (DotName beanClass : new TreeSet<>(beanClasses)) {
            classFiles.methodsRunBy(beanClass).forEach(run -> refuseCreatedInstances(beanClass, run));
        }
    }

    private void refuseCreatedInstances(DotName beanClass, BeanClassFiles.RunMethod run) {
        MethodModel method = run.method();
        ClassDesc returned = method.methodTypeSymbol().returnType();
        if (!returned.isClassOrInterface() || method.code().isEmpty()) {
            return;
        }
        DotName returnType = DotName.createSimple(returned.descriptorString()
                .substring(1, returned.descriptorString().length() - 1).replace('/', '.'));
        String creator = run.declaringClass() + "#" + method.methodName().stringValue()
                + (run.declaringClass().equals(beanClass) ? "" : ", which bean class " + beanClass + " inherits,");
        List<CodeElement> code = method.code().get().elementList();
        for (int position = 0; position < code.size(); position++) {
            if (code.get(position) instanceof InvokeInstruction invoke && invoke.opcode() == Opcode.INVOKESPECIAL
                    && invoke.name().equalsString("<init>") && !isDroppedAt(code, position + 1)) {
                DotName created = DotName.createSimple(invoke.owner().asInternalName().replace('/', '.'));
                String place = annotatedClasses.get(created);
                if (place != null && isSupertype(returnType, created)) {
                    violations.add(BEARER_AUTH_ON + place + " is not enforced for the instance of " + created
                            + " that method " + creator + " creates with new: no interceptor runs for an"
                            + " instance the container did not create. Make the class a bean and take the"
                            + " instance from the container." + NEVER_NEW);
                }
            }
        }
    }

    /**
     * Whether the next instruction drops the value on the stack: an instance that is created and thrown
     * away at once reaches no caller. An instance that is kept, in a variable or a field, counts as one
     * that can be returned; its way through the method is not followed. Not seen is an instance whose own
     * constructor hands it on, to a registry for example: like every instance that is created in one place
     * and handed on from another, it is outside what this scan reads.
     */
    private static boolean isDroppedAt(List<CodeElement> code, int position) {
        for (int next = position; next < code.size(); next++) {
            if (code.get(next) instanceof Instruction instruction) {
                return instruction.opcode() == Opcode.POP;
            }
        }
        return false;
    }

    /** Whether a value of the created class can be returned as the given type. */
    private boolean isSupertype(DotName type, DotName created) {
        if (OBJECT.equals(type)) {
            return true;
        }
        Deque<DotName> pending = new ArrayDeque<>(List.of(created));
        Set<DotName> visited = new HashSet<>();
        while (!pending.isEmpty()) {
            DotName current = pending.poll();
            if (current.equals(type)) {
                return true;
            }
            ClassInfo info = visited.add(current) ? index.getClassByName(current) : null;
            if (info != null) {
                pending.addAll(info.interfaceNames());
                if (info.superName() != null) {
                    pending.add(info.superName());
                }
            }
        }
        return false;
    }

    /** The beans ArC keeps whose class is the given type or a subtype of it. */
    private List<ClassInfo> keptBeanClasses(ClassInfo type) {
        Collection<ClassInfo> subtypes = type.isInterface()
                ? index.getAllKnownImplementors(type.name())
                : index.getAllKnownSubclasses(type.name());
        List<ClassInfo> kept = new ArrayList<>();
        if (interceptedByBeanClass.containsKey(type.name())) {
            kept.add(type);
        }
        subtypes.stream().filter(subtype -> interceptedByBeanClass.containsKey(subtype.name())).forEach(kept::add);
        return kept;
    }

    private boolean isIntercepted(ClassInfo beanClass, MethodInfo method) {
        return interceptedByBeanClass.getOrDefault(beanClass.name(), Set.of())
                .contains(signatures.of(beanClass, method));
    }

    private String whyNotIntercepted(MethodInfo method, ClassInfo beanClass) {
        if (Modifier.isPrivate(method.flags())) {
            return "ArC intercepts no private method.";
        }
        if (LIFECYCLE_CALLBACKS.stream().anyMatch(method::hasDeclaredAnnotation)) {
            return "ArC runs no such interceptor for a callback of the life cycle.";
        }
        if (method.declaringClass().isInterface() && Modifier.isAbstract(method.flags())) {
            return "the annotation of an abstract interface method does not reach the method that implements it.";
        }
        Optional<MethodInfo> hiding = privateMethodOfSuperclass(beanClass, method);
        if (hiding.isPresent()) {
            return hidingReason(hiding.get()) + " Rename the private method.";
        }
        return beanClass.name() + ", or a class between the two, overrides the method without the annotation.";
    }

    private String howToIntercept(ClassInfo beanClass, MethodInfo run) {
        return privateMethodOfSuperclass(beanClass, run)
                .map(hiding -> hidingReason(hiding) + " Rename the private method.")
                .orElse("Make the method interceptable: neither final nor private.");
    }

    private static String hidingReason(MethodInfo hiding) {
        return "the private method " + hiding.name() + " of " + hiding.declaringClass().name()
                + " has the same name and parameters, and ArC then does not intercept the method the bean"
                + " inherits.";
    }

    /**
     * A private method of that signature in the bean class or a superclass, where the method itself is
     * declared elsewhere: it overrides nothing, and the bean still runs the method it inherits.
     */
    private Optional<MethodInfo> privateMethodOfSuperclass(ClassInfo beanClass, MethodInfo method) {
        String wanted = signatures.of(beanClass, method);
        for (ClassInfo current = beanClass; current != null; current = superclass(current)) {
            for (MethodInfo declared : current.methods()) {
                if (Modifier.isPrivate(declared.flags()) && !declared.equals(method)
                        && wanted.equals(signatures.of(beanClass, declared))) {
                    return Optional.of(declared);
                }
            }
        }
        return Optional.empty();
    }

    /**
     * The method of that signature the bean runs: the first one its class or a superclass declares, a callback
     * of the life cycle included, else the most specific default method of its interfaces. A private method
     * is none of them.
     */
    private Optional<MethodInfo> runMethod(ClassInfo beanClass, MethodInfo method) {
        String wanted = signatures.of(beanClass, method);
        for (ClassInfo current = beanClass; current != null; current = superclass(current)) {
            for (MethodInfo declared : current.methods()) {
                if (isVirtual(declared) && wanted.equals(signatures.of(beanClass, declared))) {
                    return Optional.of(declared);
                }
            }
        }
        return Optional.ofNullable(businessMethods(beanClass).get(wanted));
    }

    private ClassInfo superclass(ClassInfo current) {
        DotName superName = current.superName();
        return superName == null || OBJECT.equals(superName) ? null : index.getClassByName(superName);
    }

    /**
     * The methods of the bean a class-level binding applies to, by their signature in the bean
     * ({@link BeanMethodSignatures}): those its class and its superclasses declare, then the default methods
     * of their interfaces that no class overrides, of each signature the most specific one. A supertype that
     * is in no index is not read.
     */
    private Map<String, MethodInfo> businessMethods(ClassInfo beanClass) {
        return businessMethodsByBeanClass.computeIfAbsent(beanClass.name(), _ -> collectBusinessMethods(beanClass));
    }

    private Map<String, MethodInfo> collectBusinessMethods(ClassInfo beanClass) {
        Map<String, MethodInfo> methods = new LinkedHashMap<>();
        Set<String> annotated = new HashSet<>();
        Deque<DotName> interfaces = new ArrayDeque<>();
        for (ClassInfo current = beanClass; current != null; current = superclass(current)) {
            businessMethodsOf(beanClass, current, annotated).forEach(methods::putIfAbsent);
            interfaces.addAll(current.interfaceNames());
        }
        Set<DotName> visited = new HashSet<>();
        while (!interfaces.isEmpty()) {
            ClassInfo current = index.getClassByName(interfaces.poll());
            if (current != null && visited.add(current.name())) {
                businessMethodsOf(beanClass, current, annotated).values().stream()
                        .filter(method -> !Modifier.isAbstract(method.flags()))
                        .forEach(method -> methods.merge(signatures.of(beanClass, method), method,
                                this::moreSpecific));
                interfaces.addAll(current.interfaceNames());
            }
        }
        methods.keySet().removeIf(signature -> OBJECT_METHODS.contains(signature) && !annotated.contains(signature));
        return methods;
    }

    /**
     * The business methods one type declares, by their signature in the bean. The signature of each that
     * carries an annotation is noted, also of an abstract one.
     */
    private Map<String, MethodInfo> businessMethodsOf(ClassInfo beanClass, ClassInfo declaring,
            Set<String> annotated) {
        Map<String, MethodInfo> declared = new LinkedHashMap<>();
        for (MethodInfo method : declaring.methods()) {
            if (isBusinessMethod(method)) {
                String signature = signatures.of(beanClass, method);
                declared.putIfAbsent(signature, method);
                if (!method.annotations().isEmpty()) {
                    annotated.add(signature);
                }
            }
        }
        return declared;
    }

    /**
     * Of two methods of one signature the one the bean runs: a method of a class before a default method,
     * and of two default methods the one of the interface that extends the other, in whatever order the
     * bean names the two.
     */
    private MethodInfo moreSpecific(MethodInfo known, MethodInfo candidate) {
        boolean candidateOverrides = known.declaringClass().isInterface()
                && !known.declaringClass().name().equals(candidate.declaringClass().name())
                && isSupertype(known.declaringClass().name(), candidate.declaringClass().name());
        return candidateOverrides ? candidate : known;
    }

    /**
     * A method an instance of the bean dispatches to. Whether a method of {@code Object} is one is decided
     * for the whole bean, in {@link #collectBusinessMethods}.
     */
    private static boolean isBusinessMethod(MethodInfo method) {
        return isVirtual(method) && LIFECYCLE_CALLBACKS.stream().noneMatch(method::hasDeclaredAnnotation);
    }

    /** A method the author wrote that an instance dispatches to: neither private nor static. */
    private static boolean isVirtual(MethodInfo method) {
        return !method.isConstructor() && !method.isStaticInitializer() && !method.isSynthetic()
                && !Modifier.isStatic(method.flags()) && !Modifier.isPrivate(method.flags());
    }

    /**
     * The interceptor requires what the method that runs and the bean class declare, together. An annotation
     * elsewhere that asks for more is repeated with less, and the difference would go unnoticed.
     */
    private void refuseFewerRequirements(AnnotationInstance bearerAuth, String place, ClassInfo beanClass,
            MethodInfo run) {
        for (String member : REQUIREMENT_MEMBERS) {
            Set<String> missing = requirements(bearerAuth, member);
            missing.removeAll(requirements(run.declaredAnnotation(BEARER_AUTH), member));
            missing.removeAll(requirements(beanClass.declaredAnnotation(BEARER_AUTH), member));
            if (!missing.isEmpty()) {
                violations.add(BEARER_AUTH_ON + place + " declares " + member + " that bean class "
                        + beanClass.name() + " does not require at its method " + run.name() + ": "
                        + missing.stream().map(ErrorTextSanitizer::sanitize).collect(Collectors.joining(", "))
                        + ". The interceptor requires only what the method that runs and the bean class declare."
                        + " Repeat every requirement there.");
            }
        }
    }

    private static Set<String> requirements(AnnotationInstance bearerAuth, String member) {
        AnnotationValue value = bearerAuth == null ? null : bearerAuth.value(member);
        return value == null ? new TreeSet<>() : new TreeSet<>(Arrays.asList(value.asStringArray()));
    }

    private static String describe(MethodInfo method) {
        return method.declaringClass().name() + "#" + method.name();
    }
}
