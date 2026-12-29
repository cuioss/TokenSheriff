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
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.Type;
import org.jboss.jandex.TypeVariable;

import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Gives a method the signature it has in a bean, so that two methods of one signature are one method that
 * runs: the one nearer to the bean overrides the other.
 * <p>
 * The signature of a method is its name with its erased declared parameter types. That tells an override
 * from the generic method it overrides: for {@code UserResource extends Crud<User>} the method
 * {@code create(T)} of {@code Crud} is {@code create(Object)}, and the method {@code create(User)} of the
 * bean is another one. The two are joined where the compiler joined them: it gives the bean a bridge method
 * {@code create(Object)} that calls the override, and ArC intercepts the override and leaves out the
 * generic declaration for that bridge. A method that a bridge method of a subtype stands for therefore gets
 * the signature it has with the type arguments of the bean in place of the type variables of its class,
 * {@code create(User)}, which is the signature of the override.
 * <p>
 * A method that only its package sees is overridden in that package alone. Unless a subtype in its package
 * declares it again, it runs whatever a class of another package declares, with or without a bridge method,
 * and has a signature of its own that names its class. Where such a subtype makes it public, the methods are
 * joined as any others.
 * <p>
 * Without a bridge method nothing is joined. Two overloads that only get the same parameter types through a
 * type argument, as {@code put(T)} and {@code put(List<Integer>)} in a bean that extends
 * {@code Store<List<String>>}, are two methods that both run, and each keeps its own signature.
 * <p>
 * A supertype that is used raw gives no arguments, and neither does one that is in no index: a method of it
 * that a bridge method stands for keeps its erased declared types, is taken for a method of its own, and is
 * refused where the container does not intercept it. A type variable a method declares itself is no variable
 * of its class; it is erased to its bound, with the type arguments in place of the variables the bound names.
 * <p>
 * The class is public for the reason {@link BearerAuthEnforcement} is.
 *
 * @since 1.0
 */
public final class BeanMethodSignatures {

    private final IndexView index;

    private final Map<DotName, BeanTypes> typesByBean = new HashMap<>();

    /**
     * What the supertypes of one bean class give.
     *
     * @param arguments for each supertype: the erased type each of its type variables stands for in the bean
     * @param bridges   for each signature a bridge method has: the types that declare such a bridge method
     */
    private record BeanTypes(Map<DotName, Map<String, String>> arguments, Map<String, Set<DotName>> bridges) {
    }

    /**
     * @param index the index the supertypes of a bean are read from
     */
    public BeanMethodSignatures(IndexView index) {
        this.index = index;
    }

    /**
     * @param beanClass the class of the bean
     * @param method    a method the bean class or one of its supertypes declares
     * @return the signature of the method in the bean: the one of the override, for a method a bridge method
     *         of a subtype stands for, and else its name and its erased declared parameter types
     */
    public String of(ClassInfo beanClass, MethodInfo method) {
        BeanTypes types = typesByBean.computeIfAbsent(beanClass.name(), _ -> read(beanClass));
        if (!isPackageVisible(method)) {
            return joined(types, method);
        }
        List<MethodInfo> overriding = overridingInPackage(types, method);
        if (overriding.isEmpty()) {
            // Nothing overrides it for this bean: it runs, beside any method of its name in another package
            return method.declaringClass().name() + "#" + declared(method);
        }
        return overriding.stream().filter(override -> !isPackageVisible(override)).findFirst()
                .map(_ -> joined(types, method)).orElseGet(() -> of(beanClass, overriding.getFirst()));
    }

    /** The signature a bridge method of a subtype gives the method, else its declared one. */
    private String joined(BeanTypes types, MethodInfo method) {
        String declared = declared(method);
        DotName declaring = method.declaringClass().name();
        boolean bridged = isOverridable(method) && types.bridges().getOrDefault(declared, Set.of()).stream()
                .anyMatch(bridging -> !bridging.equals(declaring) && isSubtype(bridging, declaring));
        return bridged
                ? render(method, withoutVariablesOf(method, types.arguments().getOrDefault(declaring, Map.of())))
                : declared;
    }

    /**
     * The methods that override a method only its package sees: those of its signature that a subtype in that
     * package declares, among the types of the bean. A class of another package cannot override it.
     */
    private List<MethodInfo> overridingInPackage(BeanTypes types, MethodInfo method) {
        DotName declaring = method.declaringClass().name();
        String wanted = joined(types, method);
        List<MethodInfo> overriding = new ArrayList<>();
        for (DotName candidate : types.arguments().keySet()) {
            ClassInfo type = candidate.equals(declaring)
                    || !Objects.equals(candidate.packagePrefix(), declaring.packagePrefix())
                    || !isSubtype(candidate, declaring) ? null : index.getClassByName(candidate);
            if (type != null) {
                type.methods().stream().filter(BeanMethodSignatures::isOverridable)
                        .filter(other -> wanted.equals(joined(types, other))).forEach(overriding::add);
            }
        }
        return overriding;
    }

    /** A method an instance dispatches to and the author wrote: a private or a static one is never overridden. */
    private static boolean isOverridable(MethodInfo method) {
        return !method.isSynthetic() && !method.isConstructor() && !method.isStaticInitializer()
                && !Modifier.isPrivate(method.flags()) && !Modifier.isStatic(method.flags());
    }

    private static boolean isPackageVisible(MethodInfo method) {
        return isOverridable(method) && !Modifier.isPublic(method.flags()) && !Modifier.isProtected(method.flags());
    }

    /**
     * @param method a method
     * @return its name and its erased declared parameter types
     */
    public static String declared(MethodInfo method) {
        return render(method, Map.of());
    }

    private static String render(MethodInfo method, Map<String, String> arguments) {
        return method.name() + method.parameterTypes().stream().map(type -> erased(type, arguments))
                .collect(Collectors.joining(",", "(", ")"));
    }

    private static Map<String, String> withoutVariablesOf(MethodInfo method, Map<String, String> arguments) {
        if (arguments.isEmpty() || method.typeParameters().isEmpty()) {
            return arguments;
        }
        Map<String, String> visible = new HashMap<>(arguments);
        method.typeParameters().forEach(own -> visible.remove(own.identifier()));
        return visible;
    }

    private BeanTypes read(ClassInfo beanClass) {
        BeanTypes types = new BeanTypes(new HashMap<>(), new HashMap<>());
        collect(beanClass, Map.of(), false, types);
        return types;
    }

    private void collect(ClassInfo current, Map<String, String> arguments, boolean raw, BeanTypes types) {
        if (types.arguments().putIfAbsent(current.name(), arguments) != null) {
            return;
        }
        current.methods().stream().filter(MethodInfo::isBridge).forEach(bridge -> types.bridges()
                .computeIfAbsent(declared(bridge), _ -> new HashSet<>()).add(current.name()));
        List<Type> supertypes = new ArrayList<>(current.interfaceTypes());
        if (current.superClassType() != null) {
            supertypes.add(current.superClassType());
        }
        for (Type supertype : supertypes) {
            ClassInfo declaring = index.getClassByName(supertype.name());
            if (declaring != null) {
                // The supertypes of a raw type are raw as well
                boolean rawUse = raw || supertype.kind() != Type.Kind.PARAMETERIZED_TYPE
                        && !declaring.typeParameters().isEmpty();
                collect(declaring, rawUse ? Map.of() : bind(declaring, supertype, arguments), rawUse, types);
            }
        }
    }

    private static Map<String, String> bind(ClassInfo declaring, Type usage, Map<String, String> arguments) {
        if (usage.kind() != Type.Kind.PARAMETERIZED_TYPE) {
            return Map.of();
        }
        List<TypeVariable> parameters = declaring.typeParameters();
        List<Type> given = usage.asParameterizedType().arguments();
        Map<String, String> bound = new HashMap<>();
        for (int position = 0; position < Math.min(parameters.size(), given.size()); position++) {
            bound.put(parameters.get(position).identifier(), erased(given.get(position), arguments));
        }
        return bound;
    }

    /** The erasure of a type, after each type variable the arguments know was replaced. */
    private static String erased(Type type, Map<String, String> arguments) {
        return switch (type.kind()) {
            case ARRAY -> erased(type.asArrayType().constituent(), arguments)
                    + "[]".repeat(type.asArrayType().dimensions());
            case TYPE_VARIABLE -> erasedVariable(type.asTypeVariable(), arguments);
            case UNRESOLVED_TYPE_VARIABLE -> arguments.getOrDefault(type.asUnresolvedTypeVariable().identifier(),
                    type.name().toString());
            case TYPE_VARIABLE_REFERENCE -> arguments.getOrDefault(type.asTypeVariableReference().identifier(),
                    type.name().toString());
            default -> type.name().toString();
        };
    }

    /** The argument of a type variable, else the erasure of its first bound: {@code S extends T} follows {@code T}. */
    private static String erasedVariable(TypeVariable variable, Map<String, String> arguments) {
        String argument = arguments.get(variable.identifier());
        if (argument != null) {
            return argument;
        }
        return variable.bounds().isEmpty() ? variable.name().toString()
                : erased(variable.bounds().getFirst(), arguments);
    }

    private boolean isSubtype(DotName type, DotName supertype) {
        Deque<DotName> pending = new ArrayDeque<>(List.of(type));
        Set<DotName> visited = new HashSet<>();
        while (!pending.isEmpty()) {
            DotName current = pending.poll();
            if (current.equals(supertype)) {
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
}
