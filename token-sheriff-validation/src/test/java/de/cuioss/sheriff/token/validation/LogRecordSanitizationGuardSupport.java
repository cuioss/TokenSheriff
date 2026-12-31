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
package de.cuioss.sheriff.token.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Source scanner and argument classifier of {@link LogRecordSanitizationGuardTest}.
 * <p>
 * The scanner reads Java source as text: it blanks comments and literals, finds the calls of a
 * pattern and splits their arguments at the top level. The classifier decides for one argument
 * expression whether it can carry text that nobody sanitised. It knows no types, so it accepts only
 * the forms that are safe by their shape and leaves everything else to the caller's exemption list.
 */
final class LogRecordSanitizationGuardSupport {

    /** Marks a call whose closing parenthesis the scanner did not find. */
    static final String UNPARSABLE = "<call the scanner cannot parse>";

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*");
    private static final Pattern BLANKED_LITERAL = Pattern.compile("\"\\s*\"|'\\s*'");
    private static final Pattern NUMBER = Pattern.compile("-?\\d[\\d_]*[lLfFdD]?");
    private static final Pattern RECORD_CONSTANT =
            Pattern.compile("([A-Za-z_$][\\w$]*\\.)*(INFO|WARN|ERROR)\\.[A-Z][A-Z0-9_]*");
    private static final Pattern CONSTANT = Pattern.compile("([A-Za-z_$][\\w$]*\\.)*[A-Z][A-Z0-9_]*");
    private static final Pattern NUMERIC_VIEW = Pattern.compile("[^+?:]*\\.(length|length\\(\\)|size\\(\\)|bitLength\\(\\))");
    private static final Pattern CLASS_NAME = Pattern.compile("[^+?:]*\\.getClass\\(\\)\\.get(Simple)?Name\\(\\)");
    private static final Pattern SANITIZE_CALL_START = Pattern.compile("([A-Za-z_$][\\w$]*\\.)*"
            + "(sanitize\\w*|renderCauseChain|escapeNonPrintableAscii|escapePreservingUnicode)\\(");
    private static final Pattern CONSTANT_NAME =
            Pattern.compile("([A-Za-z_$][\\w$]*\\.)*[A-Z][A-Z0-9_]*\\.(getName|name)\\(\\)");
    private static final Pattern ACCESSOR_CALL = Pattern.compile("([A-Za-z_$][\\w$]*)\\(\\)");
    private static final Pattern FORMATTED_LITERAL = Pattern.compile("\"\\s*\"\\.formatted\\(");
    private static final Pattern METHOD_HEAD =
            Pattern.compile("\\b([A-Za-z_$][\\w$]*)\\s*\\((?:[^(){};]|\\([^()]*\\))*\\)\\s*(?:throws\\s[\\w.,\\s]+)?\\{");
    private static final Set<String> NO_METHOD_NAMES =
            Set.of("if", "for", "while", "switch", "catch", "try", "synchronized", "do", "else");

    private LogRecordSanitizationGuardSupport() {
        // utility class
    }

    /**
     * One scanned call.
     *
     * @param fileName  the file name
     * @param method    the name of the enclosing method or constructor, {@code "?"} when none was found
     * @param line      the line of the call
     * @param arguments the top-level argument expressions, comments and literals blanked; the single
     *                  entry {@link #UNPARSABLE} when the call has no closing parenthesis
     * @param code      the blanked source of the whole file, for the look-up of the methods it declares
     * @param scope     the enclosing method or constructor, for the look-up of local assignments
     */
    record ScannedCall(String fileName, String method, int line, List<String> arguments, String code,
    Scope scope) {

        String location() {
            return fileName + ":" + line;
        }

        String key(String argument) {
            return fileName + "#" + method + ":" + argument;
        }

        boolean unparsable() {
            return arguments.equals(List.of(UNPARSABLE));
        }
    }

    /**
     * The method or constructor around a call.
     *
     * @param whole  its blanked source, from its head to its closing brace; empty when none was found
     * @param callAt the offset of the call in it
     */
    record Scope(String whole, int callAt) {

        /** The source up to the call. */
        String before() {
            return whole.substring(0, callAt);
        }
    }

    static List<ScannedCall> calls(String fileName, String source, Pattern callStart) {
        String code = blankOutCommentsAndLiterals(source);
        List<ScannedCall> result = new ArrayList<>();
        Matcher matcher = callStart.matcher(code);
        while (matcher.find()) {
            int open = matcher.end() - 1;
            int close = matchingParen(code, open);
            List<String> arguments = close < 0
                    ? List.of(UNPARSABLE)
                    : splitTopLevel(code.substring(open + 1, close), ',');
            result.add(new ScannedCall(fileName, enclosingMethod(code, matcher.start()),
                    lineOf(code, matcher.start()), arguments, code, enclosingScope(code, matcher.start())));
        }
        return result;
    }

    /** Whether the expression is a blanked string literal or a log record constant. */
    static boolean isTemplate(String argument) {
        return BLANKED_LITERAL.matcher(argument).matches() || RECORD_CONSTANT.matcher(argument).matches()
                || CONSTANT.matcher(argument).matches();
    }

    /**
     * Whether the expression is safe by its shape: a literal, a number, a constant (which covers an
     * enum constant) or its name, a length or size, a class name, one whole call of a sanitiser
     * ({@code sanitize...(...)} or one of the other {@code ErrorTextSanitizer} methods), a local
     * variable that is declared before the call from such a call, in a block that still encloses the
     * call, is written nowhere else in the method and is not used with a member before the call, a call of a method of the same file without
     * parameters, the only one of its name in the file, whose body only returns such a call, a conditional of two safe branches, or a
     * formatted literal of safe arguments.
     * <p>
     * {@code sanitize(a) + b} is not safe: the call does not span the whole expression. Neither is
     * {@code a + b.length}: a length or a class name counts only as the whole expression, with no
     * operator before it.
     *
     * @param argument the argument expression, blanked and normalised
     * @param code     the blanked source of the file
     * @param scope    the enclosing method of the call
     */
    static boolean isSafeByShape(String argument, String code, Scope scope) {
        // A name in capitals that the method writes is a local, whatever it looks like
        if (IDENTIFIER.matcher(argument).matches() && writes(argument, scope.whole()) > 0) {
            return isDeclaredOnceFromASanitizeCall(argument, scope);
        }
        if (BLANKED_LITERAL.matcher(argument).matches() || NUMBER.matcher(argument).matches()
                || CONSTANT.matcher(argument).matches() || NUMERIC_VIEW.matcher(argument).matches()
                || CLASS_NAME.matcher(argument).matches() || CONSTANT_NAME.matcher(argument).matches()
                || isWholeSanitizeCall(argument)) {
            return true;
        }
        Matcher accessor = ACCESSOR_CALL.matcher(argument);
        if (accessor.matches()) {
            return returnsOnlyASanitizeCall(accessor.group(1), code);
        }
        if (IDENTIFIER.matcher(argument).matches()) {
            return isDeclaredOnceFromASanitizeCall(argument, scope);
        }
        List<String> conditional = splitTopLevel(argument, '?');
        if (conditional.size() == 2) {
            List<String> branches = splitTopLevel(conditional.get(1), ':');
            return branches.size() == 2 && isSafeByShape(branches.get(0), code, scope)
                    && isSafeByShape(branches.get(1), code, scope);
        }
        Matcher formatted = FORMATTED_LITERAL.matcher(argument);
        if (formatted.lookingAt() && matchingParen(argument, formatted.end() - 1) == argument.length() - 1) {
            return splitTopLevel(argument.substring(formatted.end(), argument.length() - 1), ',').stream()
                    .allMatch(inner -> isSafeByShape(inner, code, scope));
        }
        return false;
    }

    private static boolean isWholeSanitizeCall(String expression) {
        Matcher start = SANITIZE_CALL_START.matcher(expression);
        return start.lookingAt() && matchingParen(expression, start.end() - 1) == expression.length() - 1;
    }

    private static final Set<String> NO_TYPE_NAMES =
            Set.of("else", "return", "yield", "do", "throw", "case", "new", "assert");

    private static String unqualified(String name) {
        return "(?<![\\w$.])" + Pattern.quote(name) + "\\s*";
    }

    /** The writes to the unqualified name: {@code this.name = ...} writes another variable. */
    private static long writes(String name, String source) {
        return Pattern.compile(unqualified(name) + "(?:[-+*/%&|^]|<<|>>>?)?=(?!=)").matcher(source).results().count();
    }

    /**
     * Whether the name is a local that is declared before the call, from one whole sanitiser call,
     * in a block that still encloses the call, and is written nowhere else in the method, after the
     * call included: in a loop a later write reaches the call. A declaration always runs before
     * what follows it in its block, which an assignment under a condition does not. A declaration
     * in the head of a {@code for} belongs to the loop alone and does not count, and neither does a
     * name that is used with a member before the call, as {@code ids.add(raw)} is.
     */
    private static boolean isDeclaredOnceFromASanitizeCall(String name, Scope scope) {
        String before = scope.before();
        if (writes(name, scope.whole()) != 1
                || Pattern.compile(unqualified(name) + "\\.").matcher(before).find()) {
            return false;
        }
        Matcher declaration = Pattern.compile("([\\w$]*)([>\\]]*)\\s+" + unqualified(name) + "=(?!=)").matcher(before);
        if (!declaration.find() || isNoType(declaration, before) || isWithinParentheses(before, declaration.start())) {
            return false;
        }
        int end = before.indexOf(';', declaration.end());
        return end >= 0 && isWholeSanitizeCall(normalise(before.substring(declaration.end(), end)))
                && blockIsOpenAtTheEnd(before, declaration.start());
    }

    /** Whether what stands before the name is a keyword or the arrow of a switch, and no type. */
    private static boolean isNoType(Matcher declaration, String source) {
        String word = declaration.group(1);
        String closing = declaration.group(2);
        if (closing.isEmpty()) {
            return word.isEmpty() || NO_TYPE_NAMES.contains(word);
        }
        return word.isEmpty() && closing.startsWith(">") && declaration.start(2) > 0
                && source.charAt(declaration.start(2) - 1) == '-';
    }

    /**
     * Whether the position stands directly within parentheses, as the head of a {@code for} is, and
     * not in a block of its own within them, as the body of a lambda is.
     */
    private static boolean isWithinParentheses(String source, int until) {
        StringBuilder open = new StringBuilder();
        for (int i = 0; i < until; i++) {
            char c = source.charAt(i);
            if (c == '(' || c == '{') {
                open.append(c);
            } else if ((c == ')' || c == '}') && !open.isEmpty()) {
                open.setLength(open.length() - 1);
            }
        }
        return !open.isEmpty() && open.charAt(open.length() - 1) == '(';
    }

    private static boolean blockIsOpenAtTheEnd(String code, int from) {
        int depth = 0;
        for (int i = from; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth < 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean returnsOnlyASanitizeCall(String method, String code) {
        String head = "(?<![\\w$.])" + Pattern.quote(method) + "\\(\\)\\s*(?:throws\\s[\\w.,\\s]+)?\\{";
        // Two declarations of the name, in a nested class for instance: which one the call means is
        // not decided here, so neither makes it safe
        if (Pattern.compile(head).matcher(code).results().count() != 1) {
            return false;
        }
        Matcher declaration = Pattern.compile(head + "\\s*return\\b([^;]*);\\s*\\}").matcher(code);
        return declaration.find() && isWholeSanitizeCall(normalise(declaration.group(1)));
    }

    private static String enclosingMethod(String code, int offset) {
        String name = "?";
        Matcher head = METHOD_HEAD.matcher(code);
        while (head.find() && head.start() < offset) {
            if (!NO_METHOD_NAMES.contains(head.group(1))) {
                name = head.group(1);
            }
        }
        return name;
    }

    private static final Scope NO_SCOPE = new Scope("", 0);

    /** The method or constructor around the offset. */
    private static Scope enclosingScope(String code, int offset) {
        int start = -1;
        int bodyOpen = -1;
        Matcher head = METHOD_HEAD.matcher(code);
        while (head.find() && head.start() < offset) {
            if (!NO_METHOD_NAMES.contains(head.group(1))) {
                start = head.start();
                bodyOpen = head.end() - 1;
            }
        }
        if (start < 0) {
            return NO_SCOPE;
        }
        int depth = 0;
        for (int i = bodyOpen; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return i > offset ? new Scope(code.substring(start, i + 1), offset - start) : NO_SCOPE;
            }
        }
        return NO_SCOPE;
    }

    static List<String> splitTopLevel(String expression, char separator) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        StringBuilder current = new StringBuilder();
        for (char c : expression.toCharArray()) {
            if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
            }
            if (c == separator && depth == 0) {
                parts.add(normalise(current.toString()));
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        String last = normalise(current.toString());
        if (!last.isEmpty()) {
            parts.add(last);
        }
        return parts;
    }

    private static String normalise(String argument) {
        return argument.strip().replaceAll("\\s+", " ");
    }

    private static int matchingParen(String code, int open) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static int lineOf(String code, int offset) {
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (code.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    /**
     * Replaces comments and the content of string, text-block and character literals with spaces,
     * keeping the quotes and the line breaks, so a name inside a literal is never read as an argument.
     */
    static String blankOutCommentsAndLiterals(String source) {
        char[] out = source.toCharArray();
        int length = source.length();
        int i = 0;
        while (i < length) {
            char c = source.charAt(i);
            if (source.startsWith("//", i)) {
                int end = source.indexOf('\n', i);
                end = end < 0 ? length : end;
                blank(out, i, end);
                i = end;
            } else if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                end = end < 0 ? length : end + 2;
                blank(out, i, end);
                i = end;
            } else if (source.startsWith("\"\"\"", i)) {
                int end = closingTextBlock(source, i + 3);
                blank(out, i + 3, end - 3);
                i = end;
            } else if (c == '"' || c == '\'') {
                int end = closingQuote(source, i + 1, c);
                blank(out, i + 1, end - 1);
                i = end;
            } else {
                i++;
            }
        }
        return new String(out);
    }

    private static void blank(char[] out, int from, int to) {
        for (int index = from; index < to; index++) {
            if (out[index] != '\n') {
                out[index] = ' ';
            }
        }
    }

    private static int closingTextBlock(String source, int from) {
        int i = from;
        while (i < source.length()) {
            if (source.charAt(i) == '\\') {
                i += 2;
            } else if (source.startsWith("\"\"\"", i)) {
                return i + 3;
            } else {
                i++;
            }
        }
        return source.length();
    }

    private static int closingQuote(String source, int from, char quote) {
        int i = from;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (c == '\\') {
                i += 2;
            } else if (c == quote || c == '\n') {
                return i + 1;
            } else {
                i++;
            }
        }
        return source.length();
    }
}
