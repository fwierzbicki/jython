---
name: port-from-cpython
description: Implement or extend a Python built-in type, method, function or module in core/ by porting its CPython 3.11 behaviour. Use when adding a method to str/int/list/dict etc., a builtin, an exception, a module, or an abstract-API function (PyNumber, PySequence, Abstract) that Jython lacks.
---

# Port from CPython

CPython 3.11 is the specification: Jython's behaviour, error types and error
messages should be indistinguishable from it. Jython 2 code in `src/` is prior
art for the Java side only; its semantics are Python 2 (str/bytes, int/long),
so where it disagrees with CPython 3.11, CPython wins.

1. **Read the spec.** Find the C implementation in `../cpython` (types in
   `Objects/<type>object.c`, builtins in `Python/bltinmodule.c`, the abstract
   API in `Objects/abstract.c`, modules in `Modules/`) and the tests that pin
   its edge cases in `../cpython/Lib/test/test_<topic>.py`. Read the Jython 2
   counterpart in `src/org/python/` if one exists.
   Done when you can list the argument forms, return values, and each error
   (type and exact message) the C code raises.

2. **Find its home in `core/`.** Read the class you are extending and one
   finished neighbour before writing; the conventions live there:
   - a type is `Py<Name>.java` holding
     `static final PyType TYPE = PyType.fromSpec(new PyType.Spec("name", MethodHandles.lookup()))`;
   - special methods are private methods named as in Python (`__len__`,
     `__add__`), found by name, whose signatures must match their `Slot`
     constant (`Slot.java`);
   - other methods carry `@PythonMethod` and the parameter annotations in
     `Exposed.java` (`@Default`, `@Name`, `@PositionalOnly`, ...);
   - arithmetic for `float`, `int` and `str` is generated: change
     `build-tools/python/lib/core/<Type>.py` or the hand-written half in
     `core/src/main/javaTemplate/`, never the output under `build/`.
   Done when you know which file each piece goes in.

3. **Write the tests first** in the matching JUnit class under
   `core/src/test/java/org/python/` (or a new `<Name>Test.java` beside it),
   covering the cases from step 1, including the errors. Done when they fail.

4. **Port it.** Keep the C function's structure where Java allows, so a
   reader can follow the two side by side, and mark each port:
   `// Compare CPython <c_function> in <file>.c`. Raise the same exception
   class with the same message text.
   Done when the new tests pass.

5. **Verify against CPython.** Run `./gradlew :core:test`, then
   `python3 tools/pydiff.py -c '...'` on the cases where the interpreter can
   already reach the code. Done when both pass and every case from step 1
   is covered by a test.
