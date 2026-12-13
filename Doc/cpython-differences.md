# Jython 2.7 vs CPython 2.7: which differences should stay

As of 2026-12-10. Copied from the design doc
https://claude.ai/artifact/P7tUiUESfiffdx6w4wUMsF; edit this file from now on.

A Jython difference from CPython 2.7 should stay only if the JVM forces it or Java integration needs it. Everything else is a compatibility gap to close, even if it is old and harmless.

## The rule

Ask these in order and stop at the first yes:

1. **Does the JVM make CPython's behavior impossible or very costly?** Keep the difference. Example: objects are not finalized the moment their last reference goes.
2. **Does the difference let Python and Java code work together?** Keep it. Example: `java.util.List` supports `len()`, slicing and `append`.
3. **Is it neither?** Match CPython. Example: `random.seed(42)` should give the same sequence on both.

A yes protects only the part that needs protecting. Jython cannot offer integer file descriptors cheaply, but that does not excuse an unrelated error message or a missing constant.

| Verdict | What it means | Main examples |
| --- | --- | --- |
| Keep | Document it, test it, do not "fix" it | No GIL, Java garbage collection, 32-bit `int`, UTF-16 `unicode`, Java imports and subclassing |
| Keep, but narrow | The cause is real, but the visible gap is wider than it needs to be | `os.name`, file descriptors, `sys.settrace` and code objects, `ssl`, `ctypes` |
| Close | No JVM or Java reason | Seeded `random`, regex recursion limits, `__hash__` truncation, missing pure-Python modules |

The behavior described here was observed by running the same snippets on two builds: Jython master (`1788fd257`, Java 21) and CPython 2.7.18, both on 64-bit Linux. Items taken from reading the source or test suite say so. The comparison is broad but not exhaustive.

## Keep: differences the JVM forces

These follow from running on the JVM. Emulating CPython would cost more than it returns, and in most cases CPython documents its own behavior as an implementation detail.

| Area | CPython 2.7 | Jython 2.7 | Why it stays |
| --- | --- | --- | --- |
| Object lifetime | Reference counting: `del a` runs `__del__` at once | The Java collector decides when. `__del__` runs later, and a weak reference can outlive the last strong one | The JVM has no reference counts. Code needs `with` or `close()` |
| Unclosed files | Flushed when the last reference goes | Data can stay unwritten: `del f` then reading the file back gave `''` | Same cause |
| `gc` module | Thresholds, counts, `disable()` | These raise `NotImplementedError`. `gc.collect()` returns -2 (unknown) unless objects are monitored | The Java collector has no such controls. Raising is more honest than pretending |
| Threads | The GIL runs one thread's bytecode at a time | No GIL: Python threads are Java threads and run in parallel | A main reason to choose Jython. `list.append` is still safe, but `n += 1` needs a lock on both |
| Dict iteration | Adding a key while iterating raises `RuntimeError` | No error. `dict` is backed by `ConcurrentHashMap`, so iteration is weakly consistent | Without a GIL, dicts must tolerate concurrent changes |
| Compiled code | `.pyc` bytecode | JVM classes in `name$py.class`. `co_code` is empty | Running as JVM bytecode is what lets the JIT compile it |
| Very large functions | No practical limit | The JVM's 64 KB method limit applies. Jython falls back to CPython bytecode, which needs a `.pyc` file or a CPython 2.7 command | JVM class file format |
| `int` size | `sys.maxint` is 2⁶³−1 on 64-bit Linux | `sys.maxint` is 2³¹−1. `2**31` is a `long` and prints with `L` | `int` maps to Java `int`, which overload selection relies on. 32-bit CPython builds behave the same way |
| Container size | `sys.maxsize` is 2⁶³−1 | 2³¹−1, so `xrange(2**31)` raises `OverflowError` | Java arrays are indexed by `int` |
| `unicode` contents | Lone surrogates allowed | `u'\ud800'` is rejected. Characters beyond U+FFFF still have length 1 | `unicode` is a Java `String`, which is UTF-16 |
| String hashes | CPython's own algorithm | Same value as Java's `String.hashCode()` | A string key hashes the same in a Python dict and a Java map. Separately, because this is not CPython's hash function, dict iteration order differs from CPython's. Python never guaranteed that order |
| `id()` | Memory address | Small counter, assigned on first use | Java objects move, so they have no stable address |
| `os.fork`, `pty`, `preexec_fn` | Available on POSIX | Absent or refused | Forking a multithreaded JVM is unsafe. `multiprocessing` in 2.7 builds on `fork` on POSIX |
| C extensions and C API | Supported | Not supported, so there is no `sys.getrefcount` and no `imp` support for `.so` files | CPython's ABI exposes its object layout. The Java equivalent is a Java class |

Two habits follow for anyone writing portable code: close resources explicitly, and guard shared state with locks.

## Keep: features that integrate with Java

These have no CPython counterpart, and they are the reason Jython exists. They should be protected as public API, not treated as deviations.

| Feature | What Jython does |
| --- | --- |
| Importing Java | `from java.util import ArrayList` works like a Python import, including nested classes such as `Map.Entry`. `sys.path` also has `__classpath__` and `__pyclasspath__/` entries |
| Value conversion | `str` and `unicode` become Java `String`, and Java strings come back as `unicode`. Numbers map to `int`, `long` and `float`. `datetime` values become `java.sql` date and time types |
| Collections | Java lists, maps and sets accept Python syntax: `a[-1]`, `a[0:2]`, `'k' in m`, `s \| t`. A missing map key raises `KeyError` with `m['zz']` and gives `None` with `m.get('zz')` |
| Bean properties | `d.time = 0` calls `setTime`. Constructors accept properties as keywords: `Model(maximum=50)` |
| Subclassing | A Python class can extend one Java class and any number of interfaces. Two Java superclasses raise `TypeError` |
| Overload selection | Java methods are chosen by argument type. A cost-based match for varargs is opt-in through `python.options.reflectedArgsLegacyMode=false` |
| Functions as interfaces | A Python function can be passed where Java expects a `Runnable`, `Supplier` or `Consumer` |
| Exceptions | Java exceptions can be raised and caught by their Java class |
| Arrays and locks | `jarray` creates Java arrays, and `synchronize` gives access to Java monitors |
| Keywords as attributes | `a.exec` parses, so Java methods named after Python keywords can be called |
| Configuration | The registry, `python.*` system properties and `JYTHONPATH`. A separate path variable keeps CPython's C extensions out of Jython |

### Catching Java exceptions

`except Exception` does **not** catch a Java exception, because `java.lang.Throwable` is outside Python's hierarchy. Code that calls Java needs both types:

```python
from java.lang import Exception as JavaException
try:
    Integer.parseInt('x')
except (Exception, JavaException), e:
    ...
```

The one exception observed is I/O: `except IOError` does catch `java.io.FileNotFoundException`. Keep both behaviors, since existing code depends on them, but document them prominently.

### One integration bug, now fixed

A Python function was not accepted for some of the most common Java 8 interfaces. `stream.map(lambda x: x * 2)` and `Collections.sort(a, lambda x, y: ...)` both raised "can't be coerced".

`PyFunction.__tojava__` and `PyMethod.__tojava__` looked for a single abstract method name, but also counted static methods (`Function.identity`) and redeclared `Object` methods (`Comparator.equals`). They now share `FunctionalInterfaces`, which skips both, as Java's own definition of a functional interface does. Default methods such as `Comparator.reversed()` and `Function.andThen()` also work on the result. `FunctionalInterfaceTest` in test_java_integration covers this.

## Keep, but narrow the gap

The cause is legitimate here, but more of CPython's behavior is within reach than Jython offers today.

| Area | Today | What must stay | What could move closer |
| --- | --- | --- | --- |
| `os.name`, `sys.platform` | `'java'` and `'java21.0.12.1'`. Libraries that test for `'posix'` or `'win32'` go wrong | Existing code tests for `'java'`, so the values cannot change in 2.7 | `platform.python_implementation()` already returns `'Jython'`; recommend it. The `shadowstr` type lets users make chosen callers see the host platform |
| File descriptors | `fileno()` and `os.open()` return Java objects. `os.fdopen(1)` raises `NotImplementedError` | Java does not expose integer descriptors | A table mapping small integers to Java channels would support `fdopen`, `dup` and `select.select([0], ...)` |
| Sockets and `select` | Built on Netty. No `AF_UNIX`, `socketpair`, `fromfd` or `epoll`, and many constants are missing | `epoll` and raw descriptor passing | Add plain constants, and `socketpair` over loopback |
| `ssl` | Uses Java's TLS and keystores. Reports itself as "OpenSSL 1.0.0 (as emulated by Java SSL)" | The Java security provider | Expose `HAS_ALPN`, alert constants and other names that calling code checks for |
| Frames and tracing | `sys.settrace` works, so `pdb` can run, but loops produce extra `line` events. `f_lasti` is always 0 and `f_lineno` is read-only | No CPython bytecode offsets | Remove the duplicate `line` events. Add `c_call` and `c_return` events to `sys.setprofile` |
| Code objects | The type is called `tablecode`, with no `co_consts` or `co_lnotab`. `dis` fails with `AttributeError` | There is no CPython bytecode to show | Supply harmless values for the missing attributes, and make `dis` explain why it cannot work |
| `marshal` | Data works. Code objects raise `ValueError` | Compiled code is a JVM class | Nothing needed beyond a clearer message |
| `signal` | `signal()` and `alarm()` exist. `getsignal(SIGINT)` returns a Java handler object, and `setitimer` is missing | The JVM owns process signals | Return `default_int_handler` for the default `SIGINT` handler |
| `ctypes` | Partial, built on JFFI. No `CFUNCTYPE`, `cast` or `create_string_buffer` | `pythonapi` and `py_object`, which need CPython itself | The missing functions and types |
| Text encodings | Jython asks Java's `Charset` first, so `gbk` and `shift_jis` work without CPython's C codecs | Using Java's tables | Any mapping differences from CPython. These are not measured here, but the `test_codecmaps_*` tests are listed as expected failures |
| `unicodedata` | Unicode 16.0 from ICU4J. CPython 2.7 has 5.2 | Sharing ICU4J with the rest of the runtime | Add the frozen `ucd_3_2_0` table, which `stringprep` needs |

## Close: gaps with no Java reason

Nothing about the JVM requires these. The first group comes first because it can change results without raising an error.

### Different results

| Area | CPython 2.7 | Jython 2.7 | Cause or fix |
| --- | --- | --- | --- |
| Seeded `random` | `seed(42)` then `random()` gives 0.6394… | 0.7275… | `PyRandom` wraps `java.util.Random`. Port the Mersenne Twister |
| User `__hash__` returning a `long` | `hash()` keeps the full value | Keeps only the low 32 bits, so `2**40` hashes to 0 | Fold the value the way `hash(long)` does, or many keys collide |
| Native byte order | `sys.byteorder` is `'little'` on x86 and ARM | Always `'big'`, and `struct.pack('i', 1)` follows it | Use `ByteOrder.nativeOrder()`. This changes stored data, so it needs a release note |
| Clock resolution | Microseconds | `time.time()` and `datetime.now()` stop at milliseconds | `Instant.now()` gives finer resolution from Java 9 |
| `os.system('exit 3')` on POSIX | 768, a wait status | 3 | Breaks callers that decode the status. `os.popen(...).close()` has the same problem |
| Negative `__len__` | `ValueError` | Returns -1 | Add the check |
| `cPickle.dumps('a')` output bytes | Skips unused memo entries | Writes them | Loads correctly either way, so low priority |

### Failures on valid code

| Area | Jython 2.7 today | Cause or fix |
| --- | --- | --- |
| Regex on long input | `re.match('(a\|b)*', 'ab'*100000)` raises `RuntimeError` | The Java engine recurses. CPython's has not since 2.4 |
| `1if 1else 2` | `SyntaxError` | The lexer takes `1e` as the start of an exponent |
| Dict comprehensions in `ast` | Parsed, but `ast.dump` shows no fields, and `_ast.DictComp` and `_ast.Set` are missing | Expose the node types properly |
| `sys.flags` | A Java class. Cannot be iterated, and has no `hash_randomization` | Return a proper struct sequence |
| `array.buffer_info` | Missing | The address cannot be real, but the length can |
| `python -O` | `__debug__` stays 1 and asserts still run | Implement the flag in the compiler |

### Messages and names

Doctests and log parsers compare these as text.

| Case | CPython 2.7 | Jython 2.7 |
| --- | --- | --- |
| `[][0]` | list index out of range | index out of range: 0 |
| `1.0/0` | float division by zero | float division |
| `float('x')` | could not convert string to float: x | invalid literal for float: x |
| `a b` | invalid syntax | no viable alternative at input 'b' |
| `x = "abc` | EOL while scanning string literal | no viable alternative at input '\n' |
| Releasing a free lock | `thread.error` | `ValueError` |
| `type(NotImplemented)` | `NotImplementedType` | `notimplemented` |
| `len.__doc__` | Text | `None` |

The syntax messages come straight from the ANTLR parser. They differ in wording and sometimes in column, and they are what a new user sees first.

## Standard library

Most of the library is CPython's own source, so the rule is simple: use the CPython file unless a Java dependency forces a replacement. `lib-python/2.7` holds the CPython copies, and `Lib` holds the Jython versions.

The bundled copy is old. Compared file by file, it is closest to CPython 2.7.4, with some modules such as `httplib` and `urllib` updated since. CPython 2.7 ended at 2.7.18.

| Group | Modules | Verdict |
| --- | --- | --- |
| Implemented on Java | `_socket`, `select`, `ssl`, `zlib`, `_hashlib`, `bz2`, `unicodedata`, `pyexpat`, `subprocess`, `threading`, `datetime` | Keep the Java implementation, match the CPython interface |
| Jython additions | `jarray`, `synchronize`, `jythonlib`, `zxJDBC`, `modjy` | Keep |
| Need a POSIX or C facility | `fcntl`, `termios`, `pty`, `tty`, `resource`, `curses`, `syslog`, `_testcapi`, `hotshot` | Leave absent. Some could be added through JNR if there is demand |
| Missing, and import correctly when copied in | `wave`, `sunau`, `modulefinder`, `statvfs`, `imputil`, `toaiff` | Add them to the build list, `CPythonLib.includes` |
| Missing, and need a Java part | `sqlite3`, `cProfile`, `symtable`, `audioop`, `mmap`, `stringprep`, `_warnings` | Worth porting case by case. `mmap` maps well onto Java's `MappedByteBuffer` |
| Present but out of date | `hmac` without `compare_digest`, `hashlib` without `pbkdf2_hmac` | Update first: security code depends on both |

Importing is not the same as working. `wave` imports, but writing 16-bit audio to a `StringIO` fails because Jython reports itself as big-endian.

### What the test suite says

- `Lib/test/regrtest.py` lists the test modules expected to fail or be skipped on Java. Entries range from justified (`test_dis`, `test_peepholer`) to plain gaps (`test_pyclbr`, `test_zipimport`).
- At least 46 `skipIf(is_jython, ...)` decorators give a reason such as "FIXME" or "not working on Jython". Those are known gaps that were never sorted into keep or close.

## Applying the rule

- **New behavior:** a change that departs from CPython should name the JVM limit or Java feature that requires it, in a code comment and here.
- **Tests:** a Jython skip should say which verdict applies. "JVM: no reference counting" is a reason; "not working" is a bug that needs an issue.
- **Closing a gap:** users may rely on the current behavior. Changes to seeded `random`, byte order or `os.system` need a release note, and possibly a registry option for one release.

### Suggested order

1. Add `hmac.compare_digest` and `hashlib.pbkdf2_hmac`.
2. ~~Accept Python functions for `Function`, `Comparator` and similar interfaces.~~ Done.
3. Fix `__hash__` truncation and negative `__len__`.
4. Add the missing pure-Python modules to the build.
5. Port the Mersenne Twister.
6. Make the regex engine non-recursive.
7. Align the common error messages.

### Open questions

- Which CPython release is the target: 2.7.18 throughout, or the 2.7.4-era library plus selected updates?
- Should `struct` and `sys.byteorder` follow the host, given that existing Jython data files may depend on big-endian?
- `Doc/differences.ht` in the repository still describes Jython 2.0 against CPython 2.0. Should this document replace it?
