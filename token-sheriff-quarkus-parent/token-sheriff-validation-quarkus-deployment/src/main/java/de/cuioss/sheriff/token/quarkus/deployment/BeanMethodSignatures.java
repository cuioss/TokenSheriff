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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Gives a method the signature it has in a bean: its name and its parameter types, with the type arguments
 * of the bean in place of the type variables of the supertype that declares it, and erased after that.
 * <p>
 * Two methods of one signature in a bean are one method that runs: the one nearer to the bean overrides the
 * other. For {@code UserResource extends Crud<User>} the method {@code create(T)} of {@code Crud} and the
 * method {@code create(User)} of the bean are both {@code create(User)}. The compiler gives the bean a
 * bridge method {@code create(Object)} that calls the override, and ArC intercepts the override and leaves
 * out the generic declaration. The erased declared types alone would tell the two apart and take the generic
 * declaration for a second method, one that runs without an interceptor.
 * <p>
 * A supertype that is used raw gives no arguments: its methods, and those of its own supertypes, keep
 * their erased declared types, as the compiler has them. A type variable a method declares itself is no
 * variable of its class and is erased too.
 * <p>
 * The class is public for the reason {@link BearerAuthEnforcement} is.
 *
 * @since 1.0
 */
public final class BeanMethodSignatures {

    private final IndexView index;

    /** For each bean class and each of its supertypes: the erased type each type variable stands for. */
    private final Map<DotName, Map<DotName, Map<String, String>>> argumentsByBean = new HashMap<>();

    /**
     * @param index the index the supertypes of a bean are read from; a supertype that is in no index gives
     *              no arguments
     */
    public BeanMethodSignatures(IndexView index) {
        this.index = index;
    }

    /**
     * @param beanClass the class of the bean
     * @param method    a method the bean class or one of its supertypes declares
     * @return the name and the parameter types the method has in the bean
     */
    public String of(ClassInfo beanClass, MethodInfo method) {
        Map<String, String> arguments = argumentsByBean
                .computeIfAbsent(beanClass.name(), _ -> typeArguments(beanClass))
                .getOrDefault(method.declaringClass().name(), Map.of());
        return render(method, withoutVariablesOf(method, arguments));
    }

    /**
     * @param method a method
     * @return its name and its erased declared parameter types: the signature it has where no bean is known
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

    private Map<DotName, Map<String, String>> typeArguments(ClassInfo beanClass) {
        Map<DotName, Map<String, String>> collected = new HashMap<>();
        collect(beanClass, Map.of(), false, collected);
        return collected;
    }

    private void collect(ClassInfo current, Map<String, String> arguments, boolean raw,
            Map<DotName, Map<String, String>> collected) {
        if (collected.putIfAbsent(current.name(), arguments) != null) {
            return;
        }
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
                collect(declaring, rawUse ? Map.of() : bind(declaring, supertype, arguments), rawUse, collected);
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
        if (type.kind() == Type.Kind.ARRAY) {
            return erased(type.asArrayType().constituent(), arguments)
                    + "[]".repeat(type.asArrayType().dimensions());
        }
        String variable = switch (type.kind()) {
            case TYPE_VARIABLE -> type.asTypeVariable().identifier();
            case UNRESOLVED_TYPE_VARIABLE -> type.asUnresolvedTypeVariable().identifier();
            case TYPE_VARIABLE_REFERENCE -> type.asTypeVariableReference().identifier();
            default -> null;
        };
        String argument = variable == null ? null : arguments.get(variable);
        return argument == null ? type.name().toString() : argument;
    }
}
