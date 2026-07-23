/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.platform.test.ravenwood.ravenrunner;

/**
 * Generator for the ravenrunner bash autocompletion script.
 */
public class BashCompletionGenerator {
    /**
     * Prints the bash completion script to standard output.
     */
    public static void printScript() {
        System.out.println("_ravenrunner() {");
        System.out.println("    local cur prev opts");
        System.out.println("    COMPREPLY=()");
        System.out.println("    cur=\"${COMP_WORDS[COMP_CWORD]}\"");
        System.out.println("    prev=\"${COMP_WORDS[COMP_CWORD-1]}\"");
        System.out.println("    opts=\"--sharding --class-timeout "
                + "--bash-completion --show-log-path --process-reuse --no-process-reuse "
                + "--summary-only --progress --no-progress --color --colors "
                + "--no-color --no-colors -t --test -b --build "
                + "--no-build-ravenwood-runtime -h --help\"");
        System.out.println("");
        System.out.println("    if [[ ${cur} == -* ]] ; then");
        System.out.println("        COMPREPLY=( $(compgen -W \"${opts}\" -- ${cur}) )");
        System.out.println("        return 0");
        System.out.println("    else");
        System.out.println("        local tests=\"\"");
        System.out.println("        if [[ -n \"${ANDROID_BUILD_TOP}\" ]]; then");
        System.out.println("            local list_script=\"${ANDROID_BUILD_TOP}/"
                + "frameworks/base/ravenwood/scripts/list-ravenwood-tests.sh\"");
        System.out.println("            if [[ -x \"${list_script}\" ]]; then");
        System.out.println("                tests=$(_LRT_VERBOSE=1 \"${list_script}\")");
        System.out.println("            fi");
        System.out.println("        fi");
        System.out.println("        # Make the completion case-insensitive");
        System.out.println("        local matching_tests=$(echo \"${tests}\" "
                + "| grep -i \"^${cur}\" || true)");
        System.out.println("        COMPREPLY=( $(compgen -W \"${matching_tests}\") )");
        System.out.println("        return 0");
        System.out.println("    fi");
        System.out.println("}");
        System.out.println("");
        System.out.println("complete -F _ravenrunner ravenrunner");
    }
}
