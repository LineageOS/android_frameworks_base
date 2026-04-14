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

import os
from enum import Enum, auto
import re
from collections import OrderedDict

class TokenKind(Enum):
    STRING = auto()
    BOOL = auto()
    INT = auto()
    ASSIGN_PLUS = auto()
    ASSIGN = auto()
    PLUS = auto()
    COLON = auto()
    COMMA = auto()
    LBRACE = auto()
    RBRACE = auto()
    LBRACK = auto()
    RBRACK = auto()
    LPAR = auto()
    RPAR = auto()
    ID = auto()
    COMMENT = auto()
    MULTILINE_COMMENT = auto()
    SKIP = auto()
    MISMATCH = auto()

class Addition:
    def __init__(self, operands):
        self.operands = operands
    def __repr__(self):
        return " + ".join(map(str, self.operands))
    def __eq__(self, other):
        return isinstance(other, Addition) and self.operands == other.operands

class String:
    def __init__(self, value):
        self.value = value
    def __repr__(self):
        return f"String({repr(self.value)})"
    def __eq__(self, other):
        return isinstance(other, String) and self.value == other.value

class Integer:
    def __init__(self, value):
        self.value = value
    def __repr__(self):
        return f"Integer({repr(self.value)})"
    def __eq__(self, other):
        return isinstance(other, Integer) and self.value == other.value

class Bool:
    def __init__(self, value):
        self.value = value
    def __repr__(self):
        return f"Bool({repr(self.value)})"
    def __eq__(self, other):
        return isinstance(other, Bool) and self.value == other.value

class List:
    def __init__(self, value):
        self.value = value
    def __repr__(self):
        return f"List({repr(self.value)})"
    def __eq__(self, other):
        return isinstance(other, List) and self.value == other.value

class Map:
    def __init__(self, value):
        self.value = value
    def __repr__(self):
        return f"Map({repr(self.value)})"
    def __eq__(self, other):
        return isinstance(other, Map) and self.value == other.value

class Variable:
    def __init__(self, name, value=None):
        self.name = name
        self.value = value
    def __repr__(self):
        if self.value is None:
            return f"Variable({self.name})"
        return f"Variable({self.name} = {self.value})"
    def __eq__(self, other):
        return (isinstance(other, Variable) and
                self.name == other.name and
                self.value == other.value)

class VariableAppend:
    def __init__(self, name, value):
        self.name = name
        self.value = value
    def __repr__(self):
        return f"VariableAppend({self.name} += {self.value})"
    def __eq__(self, other):
        return (isinstance(other, VariableAppend) and
                self.name == other.name and
                self.value == other.value)

class Module(OrderedDict):
    def __init__(self, module_type, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.module_type = module_type
    def __eq__(self, other):
        return (isinstance(other, Module) and
                self.module_type == other.module_type and
                super().__eq__(other))
    def __repr__(self):
        return f"Module({self.module_type}, {super().__repr__()})"

def tokenize(s):
    _TOKEN_SPECIFICATION = [
        (TokenKind.STRING,            r'"(?:[^"\\]|\\.)*"'),
        (TokenKind.BOOL,              r'\b(?:true|false)\b'),
        (TokenKind.INT,               r'\d+'),
        (TokenKind.ASSIGN_PLUS,       r'\+='),
        (TokenKind.ASSIGN,            r'='),
        (TokenKind.PLUS,              r'\+'),
        (TokenKind.COLON,             r':'),
        (TokenKind.COMMA,             r','),
        (TokenKind.LBRACE,            r'\{'),
        (TokenKind.RBRACE,            r'\}'),
        (TokenKind.LBRACK,            r'\['),
        (TokenKind.RBRACK,            r'\]'),
        (TokenKind.LPAR,              r'\('),
        (TokenKind.RPAR,              r'\)'),
        (TokenKind.ID,                r'[a-zA-Z_][a-zA-Z0-9_]*'),
        (TokenKind.COMMENT,           r'//.*'),
        (TokenKind.MULTILINE_COMMENT, r'/\*(?:.|\n)*?\*/'),
        (TokenKind.SKIP,              r'[ \t\n\r]+'),
        (TokenKind.MISMATCH,          r'.'),
    ]
    
    # We use strings for group names because re doesn't support Enum members as group names
    kind_map = {f"KIND_{i}": kind for i, (kind, _) in enumerate(_TOKEN_SPECIFICATION)}
    tok_regex = '|'.join('(?P<KIND_%d>%s)' % (i, spec[1]) for i, spec in enumerate(_TOKEN_SPECIFICATION))
    
    for mo in re.finditer(tok_regex, s):
        group_name = mo.lastgroup
        kind = kind_map[group_name]
        value = mo.group()
        if kind in (TokenKind.SKIP, TokenKind.COMMENT, TokenKind.MULTILINE_COMMENT):
            continue
        elif kind == TokenKind.MISMATCH:
            raise RuntimeError(f'Unexpected character: {value!r}')
        yield kind, value

class Parser:
    def __init__(self, tokens):
        self.tokens = list(tokens)
        self.pos = 0

    def parse(self):
        result = []
        while self.pos < len(self.tokens):
            kind, value = self._peek()
            if kind == TokenKind.ID:
                id_val = self._eat(TokenKind.ID)
                next_kind, _ = self._peek()
                if next_kind == TokenKind.ASSIGN:
                    self._eat(TokenKind.ASSIGN)
                    val = self._parse_expression()
                    var = Variable(id_val, val)
                    result.append(var)
                elif next_kind == TokenKind.ASSIGN_PLUS:
                    self._eat(TokenKind.ASSIGN_PLUS)
                    val = self._parse_expression()
                    var_append = VariableAppend(id_val, val)
                    result.append(var_append)
                elif next_kind == TokenKind.LBRACE:
                    module_type = id_val
                    module_props = self._parse_map()
                    result.append(Module(module_type, module_props))
                else:
                    raise RuntimeError(f'Unexpected token after ID {id_val}: {next_kind}')
            else:
                raise RuntimeError(f'Unexpected token at top level: {kind} ({value})')
        return result

    def _peek(self):
        if self.pos < len(self.tokens):
            return self.tokens[self.pos]
        return None, None

    def _eat(self, expected_kind=None):
        kind, value = self._peek()
        if expected_kind and kind != expected_kind:
            raise RuntimeError(f'Expected {expected_kind}, got {kind} ({value}) at token {self.pos}')
        self.pos += 1
        return value

    def _get_type_of_expression(self, obj):
        if type(obj) in (String, Integer, Bool, List, Map):
            return type(obj)
        if isinstance(obj, (Variable, VariableAppend)) and obj.value is not None:
            return self._get_type_of_expression(obj.value)
        if isinstance(obj, Addition):
            for op in obj.operands:
                t = self._get_type_of_expression(op)
                if t: return t
        return None

    def _apply_plus(self, left, right):
        operands = []
        def collect(obj):
            if isinstance(obj, Addition):
                for op in obj.operands: collect(op)
            elif hasattr(obj, 'value') and isinstance(obj.value, Addition):
                for op in obj.value.operands: collect(op)
            else:
                operands.append(obj)

        collect(left)
        collect(right)

        addition = Addition(operands)
        expr_type = self._get_type_of_expression(left) or self._get_type_of_expression(right)
        if expr_type:
            return expr_type(addition)
        return addition

    def _parse_expression(self):
        left = self._parse_primary()
        operands = None
        while True:
            kind, value = self._peek()
            if kind == TokenKind.PLUS:
                self._eat(TokenKind.PLUS)
                right = self._parse_primary()
                if operands is None:
                    operands = [left, right]
                else:
                    operands.append(right)
            else:
                break

        if operands:
            expr_type = None
            for op in operands:
                t = self._get_type_of_expression(op)
                if t:
                    expr_type = t
                    break

            # Use _apply_plus logic for consistent flattening
            res = left
            # We already have 'left' in operands[0], so we iterate from 1
            for op in operands[1:]:
                res = self._apply_plus(res, op)
            return res
        return left

    def _parse_primary(self):
        kind, value = self._peek()
        if kind == TokenKind.STRING:
            s = self._eat(TokenKind.STRING)
            # Unquote and handle escapes (at least \")
            val = s[1:-1].replace('\\"', '"').replace('\\\\', '\\')
            return String(val)
        elif kind == TokenKind.BOOL:
            b = self._eat(TokenKind.BOOL)
            return Bool(b == 'true')
        elif kind == TokenKind.INT:
            i = self._eat(TokenKind.INT)
            return Integer(int(i))
        elif kind == TokenKind.LBRACK:
            return List(self._parse_list())
        elif kind == TokenKind.LBRACE:
            return Map(self._parse_map())
        elif kind == TokenKind.ID:
            name = self._eat(TokenKind.ID)
            if self._peek()[0] == TokenKind.LPAR:
                self._eat(TokenKind.LPAR)
                args = []
                while self._peek()[0] != TokenKind.RPAR and self._peek()[0] is not None:
                    args.append(self._parse_expression())
                    if self._peek()[0] == TokenKind.COMMA:
                        self._eat(TokenKind.COMMA)
                self._eat(TokenKind.RPAR)
                return OrderedDict([("@type", "function_call"), ("name", name), ("args", args)])
            return Variable(name)
        elif kind == TokenKind.LPAR:
            self._eat(TokenKind.LPAR)
            expr = self._parse_expression()
            self._eat(TokenKind.RPAR)
            return expr
        else:
            raise RuntimeError(f'Unexpected token in expression: {kind} ({value})')

    def _parse_list(self):
        self._eat(TokenKind.LBRACK)
        elements = []
        while True:
            peek_kind = self._peek()[0]
            if peek_kind == TokenKind.RBRACK:
                self._eat(TokenKind.RBRACK)
                break
            elements.append(self._parse_expression())
            peek_kind = self._peek()[0]
            if peek_kind == TokenKind.COMMA:
                self._eat(TokenKind.COMMA)
            elif peek_kind == TokenKind.RBRACK:
                pass
            else:
                raise RuntimeError(f'Expected , or ], got {peek_kind}')
        return elements

    def _parse_map(self):
        self._eat(TokenKind.LBRACE)
        res = OrderedDict()
        while True:
            kind, value = self._peek()
            if kind == TokenKind.RBRACE:
                self._eat(TokenKind.RBRACE)
                break
            if kind == TokenKind.ID:
                key = self._eat(TokenKind.ID)
            elif kind == TokenKind.STRING:
                key = self._eat(TokenKind.STRING)
                key = key[1:-1].replace('\\"', '"').replace('\\\\', '\\')
            elif kind == TokenKind.BOOL:
                key = str(self._eat(TokenKind.BOOL) == 'true').lower()
            else:
                raise RuntimeError(f'Expected ID, STRING or BOOL key, got {kind} ({value})')
            
            self._eat(TokenKind.COLON)
            val = self._parse_expression()
            res[key] = val
            peek_kind = self._peek()[0]
            if peek_kind == TokenKind.COMMA:
                self._eat(TokenKind.COMMA)
            elif peek_kind == TokenKind.RBRACE:
                pass
            else:
                raise RuntimeError(f'Expected , or }}, got {peek_kind}')
        return res

def parse(path):
    """
    Parses an Android.bp file into a list of declarations (Modules, Variables, VariableAppends).
    
    Declarations are returned in a list in the order they appear in the file.
    All primitive values (String, Integer, Bool, List, Map) are wrapped in their respective classes.
    Variable assignments and additions are faithfully recorded.
    
    Returns:
        A list of objects (Module, Variable, or VariableAppend).
    """
    if not os.path.exists(path):
        raise FileNotFoundError(f"File not found: {path}")
    with open(path, 'r') as f:
        content = f.read()
    try:
        tokens = tokenize(content)
        parser = Parser(tokens)
        return parser.parse()
    except RuntimeError as e:
        raise RuntimeError(f"Error parsing {path}:\n {e}")

def parse_multiple(files):
    res = OrderedDict()
    for f in files:
        res[f] = parse(f)
    return res

def find_module_with_name(files, name):
    bps = parse_multiple(files)
    for bp in bps:
        for decl in bps[bp]:
            if isinstance(decl, Module) and decl.get('name') == String(name):
                return (bp, decl)
    raise LookupError(f"Could not find {name} in supplied files")
