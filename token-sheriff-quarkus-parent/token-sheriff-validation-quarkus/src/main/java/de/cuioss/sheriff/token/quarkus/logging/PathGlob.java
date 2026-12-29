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
package de.cuioss.sheriff.token.quarkus.logging;

import java.util.ArrayList;
import java.util.List;

/**
 * A URL glob that decides in bounded time whether a request path matches.
 * <p>
 * Supported are {@code **} for any number of characters across path segments, {@code *} for any number of
 * characters within one segment (no {@code /}) and {@code ?} for exactly one character within a segment.
 * Every other character stands for itself. The pattern has to cover the whole path. A line break and every
 * other control character in the path is a character like any other.
 * <p>
 * The path is chosen by the caller of the application, so the cost of a match must not depend on its
 * content. The matcher keeps, for each element of the pattern, the set of path positions that are reachable
 * and never steps back: one match costs at most the length of the pattern times the length of the path. A
 * path is matched over at most {@value #MAX_PATH_LENGTH} characters, which bounds that cost.
 * {@link CustomAccessLogFilter} asks for no longer path: it logs such a request whatever the patterns say,
 * because the start of a path alone could be given the ending of an excluded pattern.
 *
 * @since 1.0
 */
final class PathGlob {

    /** A path is matched up to this length; the rest is ignored. */
    static final int MAX_PATH_LENGTH = 2048;

    private static final char SEPARATOR = '/';

    private enum Kind {
        LITERAL, ONE_IN_SEGMENT, ANY_IN_SEGMENT, ANY
    }

    private record Element(Kind kind, char literal) {
    }

    private final List<Element> elements;

    private PathGlob(List<Element> elements) {
        this.elements = elements;
    }

    /**
     * Reads a glob.
     *
     * @param glob the pattern, for example {@code /health/**}
     * @return the matcher for it
     */
    static PathGlob compile(String glob) {
        List<Element> elements = new ArrayList<>();
        int index = 0;
        while (index < glob.length()) {
            char current = glob.charAt(index);
            if (current == '*' && index + 1 < glob.length() && glob.charAt(index + 1) == '*') {
                elements.add(new Element(Kind.ANY, current));
                index++;
            } else if (current == '*') {
                elements.add(new Element(Kind.ANY_IN_SEGMENT, current));
            } else if (current == '?') {
                elements.add(new Element(Kind.ONE_IN_SEGMENT, current));
            } else {
                elements.add(new Element(Kind.LITERAL, current));
            }
            index++;
        }
        return new PathGlob(List.copyOf(elements));
    }

    /**
     * Whether the pattern covers the path, or its first {@value #MAX_PATH_LENGTH} characters when it is longer.
     *
     * @param path the request path
     * @return {@code true} when the pattern matches
     */
    boolean matches(String path) {
        int length = Math.min(path.length(), MAX_PATH_LENGTH);
        // reachable[i]: the elements read so far can cover exactly the first i characters of the path
        boolean[] reachable = new boolean[length + 1];
        reachable[0] = true;
        for (Element element : elements) {
            reachable = advance(element, path, length, reachable);
        }
        return reachable[length];
    }

    private static boolean[] advance(Element element, String path, int length, boolean[] reachable) {
        return switch (element.kind()) {
            case LITERAL -> afterLiteral(element.literal(), path, length, reachable);
            case ONE_IN_SEGMENT -> afterOneInSegment(path, length, reachable);
            case ANY_IN_SEGMENT -> afterAny(path, length, reachable, true);
            case ANY -> afterAny(path, length, reachable, false);
        };
    }

    private static boolean[] afterLiteral(char literal, String path, int length, boolean[] reachable) {
        boolean[] next = new boolean[length + 1];
        for (int i = 0; i < length; i++) {
            next[i + 1] = reachable[i] && path.charAt(i) == literal;
        }
        return next;
    }

    /** One character is one code point: a pair of surrogates is taken as a whole. */
    private static boolean[] afterOneInSegment(String path, int length, boolean[] reachable) {
        boolean[] next = new boolean[length + 1];
        for (int i = 0; i < length; i++) {
            int width = Character.charCount(path.codePointAt(i));
            if (reachable[i] && path.charAt(i) != SEPARATOR && i + width <= length) {
                next[i + width] = true;
            }
        }
        return next;
    }

    private static boolean[] afterAny(String path, int length, boolean[] reachable, boolean withinSegment) {
        boolean[] next = new boolean[length + 1];
        next[0] = reachable[0];
        for (int i = 1; i <= length; i++) {
            boolean extended = next[i - 1] && !(withinSegment && path.charAt(i - 1) == SEPARATOR);
            next[i] = reachable[i] || extended;
        }
        return next;
    }
}
