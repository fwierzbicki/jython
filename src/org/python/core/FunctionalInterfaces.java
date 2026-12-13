// Copyright (c)2026 Jython Developers.
// Licensed to PSF under a contributor agreement.
package org.python.core;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;

/**
 * Support for coercing a Python callable to a Java interface that has a single abstract method
 * (possibly overloaded), such as {@code Runnable}, {@code java.util.function.Function} or
 * {@code java.util.Comparator}. The callable is wrapped in a {@link Proxy}, and calls to the
 * abstract method are passed to it.
 * <p>
 * As in the Java Language Specification's definition of a functional interface, static methods,
 * default methods and abstract redeclarations of the public methods of {@code Object} (such as
 * {@code Comparator.equals}) are not counted when looking for the single abstract method.
 */
class FunctionalInterfaces {

    private FunctionalInterfaces() {}

    /**
     * Return a proxy implementing interface {@code c} by calling {@code handler}, or {@code null}
     * if {@code c} is not an interface with exactly one abstract method name.
     */
    static Object proxy(Class<?> c, InvocationHandler handler) {
        if (!c.isInterface() || abstractMethodName(c) == null) {
            return null;
        }
        return Proxy.newProxyInstance(c.getClassLoader(), new Class<?>[] {c}, handler);
    }

    /**
     * The name shared by every abstract method of interface {@code c}, or {@code null} if it has
     * none or they do not all have the same name.
     */
    private static String abstractMethodName(Class<?> c) {
        String name = null;
        for (Method method : c.getMethods()) {
            if (!Modifier.isAbstract(method.getModifiers()) || isObjectMethod(method)) {
                continue;
            }
            if (name == null) {
                name = method.getName();
            } else if (!name.equals(method.getName())) {
                return null;
            }
        }
        return name;
    }

    /** Whether {@code method} has the signature of a public method of {@code Object}. */
    private static boolean isObjectMethod(Method method) {
        if (method.getDeclaringClass() == Object.class) {
            return true;
        }
        try {
            Method m = Object.class.getMethod(method.getName(), method.getParameterTypes());
            return Modifier.isPublic(m.getModifiers());
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * Handle a call on a proxy made by {@link #proxy}: {@code Object} methods and default methods
     * are answered in Java, and anything else calls {@code callable}.
     */
    static Object invoke(PyObject callable, Object proxy, Method method, Object[] args)
            throws Throwable {
        if (isObjectMethod(method)) {
            switch (method.getName()) {
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return callable.hashCode();
                case "toString":
                    return callable.toString();
                default:
                    return method.invoke(callable, args);
            }
        } else if (method.isDefault()) {
            return invokeDefault(proxy, method, args);
        }
        PyObject result;
        if (args == null || args.length == 0) {
            result = callable.__call__();
        } else {
            result = callable.__call__(Py.javas2pys(args));
        }
        return result.__tojava__(method.getReturnType());
    }

    /** {@code InvocationHandler.invokeDefault}, present from Java 16. */
    private static final Method INVOKE_DEFAULT = findMethod(InvocationHandler.class,
            "invokeDefault", Object.class, Method.class, Object[].class);

    /** {@code MethodHandles.privateLookupIn}, present from Java 9. */
    private static final Method PRIVATE_LOOKUP_IN = findMethod(MethodHandles.class,
            "privateLookupIn", Class.class, MethodHandles.Lookup.class);

    private static Method findMethod(Class<?> c, String name, Class<?>... parameterTypes) {
        try {
            return c.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException e) {
            return null;
        }
    }

    /** Run the body of default method {@code method} on {@code proxy}. */
    private static Object invokeDefault(Object proxy, Method method, Object[] args)
            throws Throwable {
        if (INVOKE_DEFAULT != null) {
            try {
                return INVOKE_DEFAULT.invoke(null, proxy, method, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }
        Class<?> declaring = method.getDeclaringClass();
        MethodHandle handle;
        try {
            MethodHandles.Lookup lookup;
            if (PRIVATE_LOOKUP_IN != null) {
                lookup = (MethodHandles.Lookup) PRIVATE_LOOKUP_IN.invoke(null, declaring,
                        MethodHandles.lookup());
            } else {
                // Java 8: a Lookup with private access to the interface may call its defaults.
                Constructor<MethodHandles.Lookup> constructor =
                        MethodHandles.Lookup.class.getDeclaredConstructor(Class.class, int.class);
                constructor.setAccessible(true);
                lookup = constructor.newInstance(declaring, MethodHandles.Lookup.PRIVATE);
            }
            handle = lookup.unreflectSpecial(method, declaring).bindTo(proxy);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new UnsupportedOperationException(
                    "cannot call default method " + method + " on a Python callable", e);
        }
        return handle.invokeWithArguments(args == null ? new Object[0] : args);
    }
}
