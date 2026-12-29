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
package de.cuioss.sheriff.token.quarkus.deployment.otherpackage;

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;

/**
 * A generic superclass in another package than its bean, with a method only its own package sees: a class of
 * another package cannot override that method, so it runs whenever {@link #call(Object)} is called.
 *
 * @param <T> the type the method takes
 */
public abstract class PackageVisibleBase<T> {

    @BearerAuth
    String handle(T value) {
        return "base " + value;
    }

    public String call(T value) {
        return handle(value);
    }
}
