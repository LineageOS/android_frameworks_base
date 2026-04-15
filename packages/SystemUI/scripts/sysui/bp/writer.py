# Copyright (C) 2026 The Android Open Source Project
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""Writer for Android.bp files, converting high-fidelity parser data back to source."""

import traceback
from .parser import (
    EndComment, BlockComment, BlankLine,
    Module, String, Bool, Integer, List, Map,
    Addition, Variable, VariableAppend
)

class IndentedLineBuilder:
    def __init__(self, indent_amount=4):
        self._chunks = []
        self._current_line = None
        self._indent_level = 0
        self._indent_amount = indent_amount

    def newLine(self):
        self._current_line = [' ' * self._indent_amount * self._indent_level]
        self._chunks.append(self._current_line)
        return self

    def increaseIndent(self):
        self._indent_level += 1
        return self

    def decreaseIndent(self):
        self._indent_level = max(self._indent_level - 1, 0)
        return self

    def append(self, msg):
        self._current_line.append(msg)
        return self

    def build(self):
        return "\n".join(("".join(chunk) for chunk in self._chunks))

def write(parser_data):
    """
    Serializes parser data back into Android.bp source format.
    """
    builder = IndentedLineBuilder()
    _write(parser_data, builder)
    return builder.build()

def _write(parser_data, indentedLineBuilder):
    for decl in parser_data:
        indentedLineBuilder.newLine()

        if isinstance(decl, Module):
            indentedLineBuilder.append(f"{decl.module_type} {{")
            indentedLineBuilder.increaseIndent()
            for prop in decl:
                indentedLineBuilder.newLine()
                _writeProperty(prop, indentedLineBuilder)
            indentedLineBuilder.decreaseIndent().newLine().append("}")
        elif isinstance(decl, Variable):
            indentedLineBuilder.append(decl.name)
            if decl.value is not None:
                indentedLineBuilder.append(" = ")
                _writeValue(decl.value, indentedLineBuilder)
        elif isinstance(decl, VariableAppend):
            (indentedLineBuilder
             .append(decl.name)
             .append(" += "))
            _writeValue(decl.value, indentedLineBuilder)
        elif isinstance(decl, BlockComment):
            (indentedLineBuilder
             .append("/*")
             .append(decl.text)
             .append("*/"))
        elif isinstance(decl, EndComment):
            (indentedLineBuilder
             .append(" " * (decl.col - 1))  #TODO: keep comments lined up with their neighbors
             .append("// ")
             .append(decl.text))
        elif isinstance(decl, BlankLine):
            pass
        else:
            raise TypeError("Unknown or invalid declaration in parser_data: " + decl)

def _writeProperty(prop, indentedLineBuilder):
    indentedLineBuilder.append(prop.name.value).append(": ")
    _writeValue(prop.value, indentedLineBuilder)
    indentedLineBuilder.append(",")

def _writeValue(value, indentedLineBuilder):
    #TODO: Write out inline comments
    if isinstance(value.value, Addition):
        _writeAddition(value.value, indentedLineBuilder)
    elif isinstance(value, Variable):
        indentedLineBuilder.append(value.name)
    elif isinstance(value, String):
        indentedLineBuilder.append('"').append(value.value).append('"')
    elif isinstance(value, Integer):
        indentedLineBuilder.append(str(value.value))
    elif isinstance(value, Bool):
        indentedLineBuilder.append("true" if value.value else "false")
    elif isinstance(value, List):
        indentedLineBuilder.append("[")
        indentedLineBuilder.increaseIndent()
        for v in value:
            indentedLineBuilder.newLine()
            _writeValue(v, indentedLineBuilder)
            indentedLineBuilder.append(",")  # trailing comma's in bp files are fine.
        indentedLineBuilder.decreaseIndent().newLine().append("]")
    elif isinstance(value, Map):
        indentedLineBuilder.append("{")
        indentedLineBuilder.increaseIndent()
        for prop in value:
            indentedLineBuilder.newLine()
            _writeProperty(prop, indentedLineBuilder)
        indentedLineBuilder.decreaseIndent().newLine().append("}")

def _writeAddition(value, indentedLineBuilder):
    first = True
    for op in value:
        if not first:
            indentedLineBuilder.append(" + ")
        _writeValue(op, indentedLineBuilder)
        first = False


