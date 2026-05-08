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
    Comment, EndComment, BlockComment, BlankLine,
    Module, Property, String, Bool, Integer, List, Map,
    Addition, Primitive, Variable, VariableAppend, Identifier
)

class IndentedLineBuilder:
    def __init__(self, indent_amount=4):
        self._lines = []
        self._current_line = None
        self._indent_level = 0
        self._indent_amount = indent_amount

    def newLine(self):
        if not self._current_line is None:
            self._current_line.append('\n')
        self._current_line = []
        self._lines.append(self._current_line)
        return self

    def increaseIndent(self):
        self._indent_level += 1
        return self

    def decreaseIndent(self):
        self._indent_level = max(self._indent_level - 1, 0)
        return self

    def append(self, msg):
        if len(self._current_line) == 0:
            self._current_line.append(' ' * self._indent_amount * self._indent_level)
        self._current_line.append(msg)
        return self

    def padTo(self, amount):
        cur_amount = sum(len(s) for s in self._current_line)
        if amount > cur_amount:
            self._current_line.append(" " * (amount - cur_amount))
        return self

    def build(self):
        self._current_line.append('\n')
        return "".join(("".join(chunks) for chunks in self._lines))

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
                _writeCollectionItem(prop, indentedLineBuilder)
            indentedLineBuilder.decreaseIndent().newLine().append("}")
        elif isinstance(decl, Variable):
            indentedLineBuilder.append(decl.name)
            if decl.value is not None:
                indentedLineBuilder.append(" = ")
                _writeValue(decl.value, indentedLineBuilder)
        elif isinstance(decl, VariableAppend):
            indentedLineBuilder.append(decl.name).append(" += ")
            _writeValue(decl.value, indentedLineBuilder)
        elif isinstance(decl, Comment):
            _writeCommentEmptyLine(decl, indentedLineBuilder)
        elif isinstance(decl, BlankLine):
            pass
        else:
            raise TypeError("Unknown or invalid declaration in parser_data: " + decl)


def _writeCollectionItem(item, indentedLineBuilder):
    if isinstance(item, BlankLine):
        pass
    elif isinstance(item, Comment):
        _writeCommentEmptyLine(item, indentedLineBuilder)
    else:
        if isinstance(item, Property):
            _writeProperty(item, indentedLineBuilder)
        else:
            _writeValue(item, indentedLineBuilder)
        indentedLineBuilder.append(",")  # trailing comma's in bp files are fine.

    # Write comments after the comma
    for i, c in enumerate(getattr(item, 'post_comma', [])):
        indentedLineBuilder.append(" ")
        if i == 0:
            indentedLineBuilder.append(" ")  # First comment gets two spaces.
        _writeCommentInLine(c, indentedLineBuilder)

def _writeProperty(prop, indentedLineBuilder):
    _writeValue(prop.name, indentedLineBuilder)
    indentedLineBuilder.append(": ")
    _writeValue(prop.value, indentedLineBuilder)

def _writeValue(value, indentedLineBuilder):
    #  Write comments before the value
    if isinstance(value, Primitive):
        for c in value.pre_comments:
            _writeCommentInLine(c, indentedLineBuilder)
            indentedLineBuilder.append(" ")
    val_attr = getattr(value, 'value', None)

    # Write the value
    if isinstance(val_attr, Addition):
        _writeAddition(val_attr, indentedLineBuilder)
    elif isinstance(value, Variable):
        indentedLineBuilder.append(value.name)
    elif isinstance(value, Identifier):
        indentedLineBuilder.append(value.value)
    elif isinstance(value, String):
        indentedLineBuilder.append('"').append(value.value).append('"')
    elif isinstance(value, Integer):
        indentedLineBuilder.append(str(value.value))
    elif isinstance(value, Bool):
        indentedLineBuilder.append("true" if value.value else "false")
    elif isinstance(value, List):
        indentedLineBuilder.append("[")
        indentedLineBuilder.increaseIndent()
        for item in value:
            indentedLineBuilder.newLine()
            _writeCollectionItem(item, indentedLineBuilder)
        indentedLineBuilder.decreaseIndent().newLine().append("]")
    elif isinstance(value, Map):
        indentedLineBuilder.append("{")
        indentedLineBuilder.increaseIndent()
        for item in value:
            indentedLineBuilder.newLine()
            _writeCollectionItem(item, indentedLineBuilder)
        indentedLineBuilder.decreaseIndent().newLine().append("}")

    # Write comments after the value
    if isinstance(value, Primitive):
        for c in value.post_comments:
            indentedLineBuilder.append(" ")
            if isinstance(c, EndComment):
                indentedLineBuilder.append(" ")
            _writeCommentInLine(c, indentedLineBuilder)

def _writeAddition(addition, indentedLineBuilder):
    first = True
    for op in addition:
        if not first:
            indentedLineBuilder.append(" + ")
        _writeValue(op, indentedLineBuilder)
        first = False

def _writeCommentEmptyLine(comment, builder):
    if isinstance(comment, EndComment):
        builder.padTo(comment.col - 1)
    _writeCommentInLine(comment, builder)

def _writeCommentInLine(comment, builder):
    if isinstance(comment, BlockComment):
        builder.append("/*").append(comment.text).append("*/")
    elif isinstance(comment, EndComment):
        builder.append("// ").append(comment.text)
