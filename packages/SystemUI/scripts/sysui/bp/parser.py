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

from collections import OrderedDict
import copy
from enum import Enum, auto
import os
import re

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
    WS = auto()
    NL = auto()
    BLOCK_COMMENT = auto()
    END_COMMENT = auto()
    BLANK_LINE = auto()
    MISMATCH = auto()

class Property:
    def __init__(self, name, value):
        self.name = name
        self.value = value
    def __eq__(self, other):
        return (isinstance(other, Property) and
                self.name == other.name and
                self.value == other.value)
    def __repr__(self):
        return f"Property({self.name}, {self.value})"

class Comment:
    def __init__(self, text):
        self.text = text
    def __eq__(self, other):
        return type(self) is type(other) and self.text == other.text
    def __repr__(self):
        return f"{type(self).__name__}({repr(self.text)})"

class BlockComment(Comment):
    pass

class EndComment(Comment):
    pass

class BlankLine:
    def __eq__(self, other):
        return type(self) is type(other)
    def __repr__(self):
        return "BlankLine()"

class Addition(list):
    def __init__(self, operands):
        super().__init__(operands)
    def __repr__(self):
        return " + ".join(map(str, self))
    def __eq__(self, other):
        return isinstance(other, Addition) and list(self) == list(other)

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

class List(list):
    @property
    def value(self): return list(self)
    def __repr__(self):
        return f"List({super().__repr__()})"
    def __eq__(self, other):
        return isinstance(other, List) and list(self) == list(other)

class ImmutableMapping(list):
    """A read-only dict-like class for Modules and Maps.

    Importantly, this can store non-key-value pairs in its ordering, to allow for blank lines and
    comments inline in the map declaration.

    items should be a list of Property, Comment, and BlankLine. Their order will be maintained.
    """
    def __contains__(self, item):
        try:
            _ = self[item]
            return True
        except KeyError:
            pass
        return super().__contains__(item)

    def __getitem__(self, key):
        if isinstance(key, (int, slice)):
            return super().__getitem__(key)
        for item in self:
            if isinstance(item, Property):
                # if isinstance(key, Identifier) and item.name == key:
                #     return item
                if item.name.value == key:
                    return item
        raise KeyError(key)

    def get(self, key, default=None):
        if key in self:
            return self[key]
        return default

    def __eq__(self, other):
        return isinstance(other, type(self)) and super().__eq__(other)

    def __setitem__(self, index, value):
        raise TypeError("'ImmutableMapping' object does not support item assignment")

    def __delitem__(self, index):
        raise TypeError("'ImmutableMapping' object does not support item deletion")

    def append(self, value):
        raise TypeError("'ImmutableMapping' object is read-only")

    def extend(self, values):
        raise TypeError("'ImmutableMapping' object is read-only")

    def insert(self, index, value):
        raise TypeError("'ImmutableMapping' object is read-only")

    def pop(self, index=-1):
        raise TypeError("'ImmutableMapping' object is read-only")

    def remove(self, value):
        raise TypeError("'ImmutableMapping' object is read-only")

    def clear(self):
        raise TypeError("'ImmutableMapping' object is read-only")

    def reverse(self):
        raise TypeError("'ImmutableMapping' object is read-only")

    def sort(self, *args, **kwargs):
        raise TypeError("'ImmutableMapping' object is read-only")

class Map(ImmutableMapping):
    @property
    def value(self): return self
    def __repr__(self):
        return f"Map({repr(list(self))})"

    def __copy__(self):
        return Map(self)

    def __deepcopy__(self, memo):
        items = copy.deepcopy(list(self), memo)
        return Map(items)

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

class Module(ImmutableMapping):
    """Represents a map ({...}) with dictionary-like access and interleaved metadata."""
    def __init__(self, module_type, items):
        self.module_type = module_type
        super().__init__(items)

    def __eq__(self, other):
        return super().__eq__(other) and self.module_type == other.module_type

    def __repr__(self):
        return f"Module({self.module_type}, {repr(list(self))})"

    def __copy__(self):
        return Module(self.module_type, self)

    def __deepcopy__(self, memo):
        items = copy.deepcopy(list(self), memo)
        return Module(self.module_type, items)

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
        (TokenKind.END_COMMENT,       r'//.*'),
        (TokenKind.BLOCK_COMMENT,     r'/\*(?:.|\n)*?\*/'),
        (TokenKind.WS,                r'[ \t]+'),
        (TokenKind.NL,                r'[\n\r]'),
        (TokenKind.MISMATCH,          r'.'),
    ]

    kind_map = {f"KIND_{i}": kind for i, (kind, _) in enumerate(_TOKEN_SPECIFICATION)}
    tok_regex = '|'.join('(?P<KIND_%d>%s)' % (i, spec[1]) for i, spec in enumerate(_TOKEN_SPECIFICATION))
    
    raw_tokens = []
    for mo in re.finditer(tok_regex, s):
        group_name = mo.lastgroup
        kind = kind_map[group_name]
        value = mo.group()
        if kind == TokenKind.MISMATCH:
            raise RuntimeError(f'Unexpected character: {value!r}')
        raw_tokens.append((kind, value))

    i = 0
    while i < len(raw_tokens):
        kind, value = raw_tokens[i]
        if kind == TokenKind.WS:
            i += 1
            continue
        if kind == TokenKind.NL:
            yield TokenKind.NL, value
            i += 1
            continue
        if kind in (TokenKind.END_COMMENT, TokenKind.BLOCK_COMMENT):
            before_is_standalone = True
            # First step backwards through the tokens, finding any non-whitespace tokens on the
            # same line as the comment.
            for k in range(i - 1, -1, -1):
                pk, pv = raw_tokens[k]
                if pk == TokenKind.NL: break
                if pk != TokenKind.WS:
                    before_is_standalone = False
                    break
            after_is_standalone = True
            # Then step forwards through the tokens, finding any non-whitespace tokens on the same
            # line as the comment.
            for k in range(i + 1, len(raw_tokens)):
                nk, nv = raw_tokens[k]
                if nk == TokenKind.NL: break
                if nk != TokenKind.WS:
                    after_is_standalone = False
                    break

            # If the only thing on this line is a comment, yield it
            # We don't currently support inline-comments with non-comment tokens.
            if before_is_standalone and after_is_standalone:
                yield kind, value
            i += 1
            continue
        yield kind, value
        i += 1

class Parser:
    def __init__(self, tokens):
        self.tokens = self._collsapse_newlines(tokens)
        self.pos = 0

    def _collsapse_newlines(self, tokens):
        filtered = []
        i = 0
        tokens = list(tokens)
        while i < len(tokens):
            kind, value = tokens[i]
            i += 1
            if kind == TokenKind.NL:
                # The first newline we encounter simply represents going to the next line.
                # A second newline immediately following it represents a blank line.
                # Any immediate subsequent newlines are ignored.
                has_multiple_nl = False
                while i < len(tokens) and tokens[i][0] == TokenKind.NL:
                    has_multiple_nl = True
                    i += 1
                if has_multiple_nl:
                    filtered.append((TokenKind.BLANK_LINE, None))
            else:
                filtered.append((kind, value))
        return filtered

    def parse(self):
        result = []
        while self.pos < len(self.tokens):
            kind, value = self._peek()
            if kind == TokenKind.BLOCK_COMMENT:
                result.append(BlockComment(self._eat(TokenKind.BLOCK_COMMENT)))
            elif kind == TokenKind.END_COMMENT:
                result.append(EndComment(self._eat(TokenKind.END_COMMENT)))
            elif kind == TokenKind.BLANK_LINE:
                self._eat(TokenKind.BLANK_LINE)
                result.append(BlankLine())
            elif kind == TokenKind.ID:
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
                    items = self._parse_map_items()
                    result.append(Module(module_type, items))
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
            for op in obj:
                t = self._get_type_of_expression(op)
                if t: return t
        return None

    def _apply_plus(self, left, right):
        operands = []
        def collect(obj):
            if isinstance(obj, Addition):
                for op in obj: collect(op)
            elif hasattr(obj, 'value') and isinstance(obj.value, Addition):
                for op in obj.value: collect(op)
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
            res = left
            for op in operands[1:]:
                res = self._apply_plus(res, op)
            return res
        return left

    def _parse_primary(self):
        kind, value = self._peek()
        if kind == TokenKind.STRING:
            s = self._eat(TokenKind.STRING)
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
            return Map(self._parse_map_items())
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
            kind, value = self._peek()
            if kind == TokenKind.RBRACK:
                self._eat(TokenKind.RBRACK)
                break
            if kind == TokenKind.BLOCK_COMMENT:
                elements.append(BlockComment(self._eat(TokenKind.BLOCK_COMMENT)))
                continue
            elif kind == TokenKind.END_COMMENT:
                elements.append(EndComment(self._eat(TokenKind.END_COMMENT)))
                continue
            elif kind == TokenKind.BLANK_LINE:
                self._eat(TokenKind.BLANK_LINE)
                elements.append(BlankLine())
                continue
            elements.append(self._parse_expression())
            peek_kind = self._peek()[0]
            if peek_kind == TokenKind.COMMA:
                self._eat(TokenKind.COMMA)
            elif peek_kind == TokenKind.RBRACK:
                pass
            else:
                raise RuntimeError(f'Expected , or ], got {peek_kind}')
        return elements

    def _parse_map_items(self):
        self._eat(TokenKind.LBRACE)
        items = []
        while True:
            kind, value = self._peek()
            if kind == TokenKind.RBRACE:
                self._eat(TokenKind.RBRACE)
                break
            if kind == TokenKind.BLOCK_COMMENT:
                items.append(BlockComment(self._eat(TokenKind.BLOCK_COMMENT)))
                continue
            elif kind == TokenKind.END_COMMENT:
                items.append(EndComment(self._eat(TokenKind.END_COMMENT)))
                continue
            elif kind == TokenKind.BLANK_LINE:
                self._eat(TokenKind.BLANK_LINE)
                items.append(BlankLine())
                continue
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
            items.append(Property(key, val))
            peek_kind = self._peek()[0]
            if peek_kind == TokenKind.COMMA:
                self._eat(TokenKind.COMMA)
            elif peek_kind == TokenKind.RBRACE:
                pass
            else:
                raise RuntimeError(f'Expected , or }}, got {peek_kind}')
        return items

def parse(path):
    """
    Parses an Android.bp file into a list of declarations
    
    Declarations are returned in a list in the order they appear in the file.
    All primitive values (String, Integer, Bool, List, Map) are wrapped in their respective classes.
    Variable assignments and additions are faithfully recorded.
    
    Returns:
        A list of objects (Module, Variable, BlockComment, EndComment, or BlankLine).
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
