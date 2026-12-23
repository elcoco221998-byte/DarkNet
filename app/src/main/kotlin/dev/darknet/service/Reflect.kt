package dev.darknet.service

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy

internal object Reflect {

    private fun isCompatible(paramType: Class<*>, arg: Any?): Boolean {
        if (arg == null) return !paramType.isPrimitive
        if (paramType.isInstance(arg)) return true
        if (!paramType.isPrimitive) return false
        return when (paramType) {
            Boolean::class.javaPrimitiveType -> arg is Boolean
            Int::class.javaPrimitiveType -> arg is Int
            Long::class.javaPrimitiveType -> arg is Long
            Float::class.javaPrimitiveType -> arg is Float
            Double::class.javaPrimitiveType -> arg is Double
            Short::class.javaPrimitiveType -> arg is Short
            Byte::class.javaPrimitiveType -> arg is Byte
            Char::class.javaPrimitiveType -> arg is Char
            else -> false
        }
    }

    fun newInstance(className: String, vararg args: Any?): Any {
        val cls = Class.forName(className)
        val ctor = cls.declaredConstructors.firstOrNull { c ->
            c.parameterCount == args.size &&
                c.parameterTypes.indices.all { i -> isCompatible(c.parameterTypes[i], args[i]) }
        } ?: throw NoSuchMethodException("No matching constructor for $className(${args.size})")
        ctor.isAccessible = true
        return ctor.newInstance(*args)
    }

    fun invoke(target: Any, methodName: String, vararg args: Any?): Any? {
        val cls = target.javaClass
        val methods = ArrayList<Method>()
        var cur: Class<*>? = cls
        while (cur != null) {
            methods.addAll(cur.declaredMethods)
            cur = cur.superclass
        }
        methods.addAll(cls.methods)
        val method = methods.firstOrNull { m ->
            m.name == methodName &&
                m.parameterCount == args.size &&
                m.parameterTypes.indices.all { i -> isCompatible(m.parameterTypes[i], args[i]) }
        } ?: throw NoSuchMethodException("No matching method ${cls.name}.$methodName(${args.size})")
        method.isAccessible = true
        return method.invoke(target, *args)
    }

    fun proxy(interfaceName: String, handler: (name: String, args: Array<Any?>) -> Unit): Any {
        val cls = Class.forName(interfaceName)
        return Proxy.newProxyInstance(cls.classLoader, arrayOf(cls)) { obj, method, rawArgs ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(obj)
                "equals" -> obj === rawArgs?.firstOrNull()
                "toString" -> "DarkNet:${cls.simpleName}"
                else -> {
                    runCatching { handler(method.name, rawArgs ?: emptyArray()) }
                    when (method.returnType) {
                        Boolean::class.javaPrimitiveType -> false
                        Int::class.javaPrimitiveType -> 0
                        Long::class.javaPrimitiveType -> 0L
                        Float::class.javaPrimitiveType -> 0f
                        Double::class.javaPrimitiveType -> 0.0
                        else -> null
                    }
                }
            }
        }
    }

    fun findField(cls: Class<*>, name: String): Field {
        var cur: Class<*>? = cls
        while (cur != null) {
            runCatching { return cur.getDeclaredField(name) }
            cur = cur.superclass
        }
        throw NoSuchFieldException("${cls.name}.$name")
    }
}
