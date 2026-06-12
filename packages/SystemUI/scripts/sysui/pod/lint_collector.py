import abc
from collections import OrderedDict


import bp

class LintCollector:
    """Collects and groups lint errors by pod base directory, file, and module."""
    def __init__(self, logger):
        self.errors = []
        self.logger = logger

    def add_error(self, result):
        self.errors.append(result)

    def has_findings(self):
        return len(self.errors) != 0

    def fixes_available(self):
        return any((e.has_fix() for e in self.errors))

    def apply_fixes(self, parsed_bps):
        fixed_bps = {}
        num_fixes = 0
        for e in self.errors:
            if e.has_fix():
                fixed_bps[e.android_bp] = e.fix(
                    fixed_bps.get(e.android_bp, parsed_bps[e.android_bp]))
                num_fixes += 1

        return (num_fixes, fixed_bps)

    def formatted_results(self):
        """Returns all collected lint errors grouped by pod, file, and module.

        Example output:
        frameworks/base/packages/SystemUI/pods:
            foo/Android.bp:
                com.android.systemui.foo_api:
                    ERROR: API module name 'wrong_name' does not match expected name 'com.android.systemui.foo_api'
                    Fix Available
        """
        grouped = OrderedDict()
        for result in self.errors:
            pod_base_dir = str(result.pod_base_dir)
            android_bp = str(result.android_bp.relative_to(result.pod_base_dir))
            msg = result.msg
            module_name = result.module_name or "[FILE LEVEL]"

            if pod_base_dir not in grouped:
                grouped[pod_base_dir] = OrderedDict()
            if android_bp not in grouped[pod_base_dir]:
                grouped[pod_base_dir][android_bp] = OrderedDict()
            if module_name not in grouped[pod_base_dir][android_bp]:
                grouped[pod_base_dir][android_bp][module_name] = {
                    "msgs": [],
                    "has_fix": False
                }

            grouped[pod_base_dir][android_bp][module_name]["msgs"].append(msg)
            grouped[pod_base_dir][android_bp][module_name]["has_fix"] |= result.has_fix()

        lines = []
        for pod_base_dir in sorted(grouped.keys()):
            bps = grouped[pod_base_dir]
            lines.append(f"{BLUE}{pod_base_dir}:{RESET}")
            for android_bp in sorted(bps.keys()):
                modules = bps[android_bp]
                lines.append(f"    {android_bp}:")
                for module_name in sorted(modules.keys()):
                    module_data = modules[module_name]
                    lines.append(f"        {module_name}:")
                    for msg in module_data["msgs"]:
                        lines.append(f"            {RED}ERROR:{RESET} {msg}")
                    if module_data["has_fix"]:
                        lines.append(f"            {CYAN}Fix Available{RESET}")
        return "\n".join(lines)

    def print_all(self):
        """Prints all collected lint errors grouped by pod, file, and module."""
        self.logger.warn(self.formatted_results())

class LintResult(abc.ABC):
    """Encapsulates the context and message of a lint error."""
    def __init__(self, pod_base_dir, android_bp_path, module, rule, msg):
        self.pod_base_dir = pod_base_dir
        self.android_bp = pod_base_dir / android_bp_path
        self.rule = rule
        self.msg = msg
        self.module_name = module["name"].value.value if module is not None else None

    @classmethod
    def build_factory(cls, pod_base_dir, android_bp_path, module, rule):
        return lambda msg: cls(pod_base_dir, android_bp_path, module, rule, msg)

    def has_fix(self):
        return self.rule.has_fix()

class AndroidBpLintResult(LintResult):
    """A LintResult that occurs at the file-level, as opposed to the individual module level."""
    def __init__(self, pod_base_dir, android_bp_path, rule, msg):
        super().__init__(pod_base_dir, android_bp_path, None, rule, msg)

    @classmethod
    def build_factory(cls, pod_base_dir, android_bp_path, rule):
        return lambda msg: cls(pod_base_dir, android_bp_path, rule, msg)

    def fix(self, parsed_bp):
        if not self.has_fix():
            return parsed_bp

        return self.rule.fix(parsed_bp)

class ModuleLintResult(LintResult):
    """A LintResult scoped and targeted to an individual module."""
    def __init__(self, pod_base_dir, android_bp_path, module, rule, msg):
        super().__init__(pod_base_dir, android_bp_path, module, rule, msg)

    def fix(self, parsed_bp):
        if not self.has_fix():
            return parsed_bp

        module = bp.parser.find_module_with_name(parsed_bp, self.module_name)
        new_module = self.rule.fix(module)

        bp.composer.upsert_module(new_module, parsed_bp)
        return parsed_bp

# Standard ANSI codes
RED   = "\033[1;31m"
BLUE  = "\033[1;34m"
CYAN  = "\033[1;36m"
GREEN = "\033[0;32m"
RESET = "\033[0;0m"
BOLD  = "\033[;1m"
