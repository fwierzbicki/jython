# Jython 2.7 vs CPython 2.7: gaps to close

Jython should differ from CPython 2.7 only where the JVM forces it or Java
integration needs it. The differences below have neither reason, and they
change results without raising an error, so they should be fixed.

Source: the "Close: gaps with no Java reason" section of the design doc
https://claude.ai/artifact/P7tUiUESfiffdx6w4wUMsF (observed 2026-12-10 on
Jython master `1788fd257` with Java 21, against CPython 2.7.18, 64-bit Linux).

## Different results

| Area | CPython 2.7 | Jython 2.7 | Cause or fix |
| --- | --- | --- | --- |
| Seeded `random` | `seed(42)` then `random()` gives 0.6394... | 0.7275... | `PyRandom` wraps `java.util.Random`. Port the Mersenne Twister |
| User `__hash__` returning a `long` | `hash()` keeps the full value | Keeps only the low 32 bits, so `2**40` hashes to 0 | Fold the value the way `hash(long)` does, or many keys collide |
| Native byte order | `sys.byteorder` is `'little'` on x86 and ARM | Always `'big'`, and `struct.pack('i', 1)` follows it | Use `ByteOrder.nativeOrder()`. This changes stored data, so it needs a release note |
| Clock resolution | Microseconds | `time.time()` and `datetime.now()` stop at milliseconds | `Instant.now()` gives finer resolution from Java 9 |
| `os.system('exit 3')` on POSIX | 768, a wait status | 3 | Breaks callers that decode the status. `os.popen(...).close()` has the same problem |
| Negative `__len__` | `ValueError` | Returns -1 | Add the check |
| `cPickle.dumps('a')` output bytes | Skips unused memo entries | Writes them | Loads correctly either way, so low priority |
