package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import io.namastack.once.RequestFingerprint
import org.springframework.aop.framework.AopProxyUtils
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.core.ResolvableType
import org.springframework.util.ClassUtils
import java.lang.reflect.Method

/**
 * Resolves the fingerprint parameters and their providers for an idempotent method on its concrete target class.
 *
 * Annotations from matching interface, superclass, and implementation declarations are combined.
 * Repeated annotations on the same parameter must select the same provider.
 *
 * @param beanFactory Registry used to select provider beans by subject type, class, or bean name.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal class FingerprintParameterResolver(
    private val beanFactory: ConfigurableListableBeanFactory,
) {
    private val providerInterface = IdempotencyFingerprintProvider::class.java

    /**
     * Selects the parameters and providers used to fingerprint invocations of the method.
     *
     * @param declarations Matching declarations with the concrete implementation first.
     * @param targetClass Application class used to resolve generic parameter types.
     * @return Validated parameters in method signature order, empty when the method has no fingerprint annotation.
     * @throws IllegalArgumentException if annotations conflict, a provider cannot accept its parameter type,
     * a provider version is less than 1, or more than 16 parameters are annotated.
     * @throws org.springframework.beans.BeansException if Spring cannot resolve a provider bean.
     */
    fun resolve(
        declarations: List<Method>,
        targetClass: Class<*>,
    ): List<FingerprintParameter> {
        val method = declarations.first()
        val annotations =
            IdempotentAnnotationResolver
                .findParameterAnnotations<IdempotencyFingerprint>(declarations)
                .sortedBy { it.index }
        require(annotations.distinctBy { it.index }.size == annotations.size) {
            "Repeated @IdempotencyFingerprint annotations on a parameter must select the same provider: $method"
        }

        val parameters =
            annotations.map { (parameterIndex, annotation) ->
                createFingerprintParameter(method, parameterIndex, annotation, targetClass)
            }
        validateParameters(parameters)

        return parameters
    }

    private fun createFingerprintParameter(
        method: Method,
        parameterIndex: Int,
        annotation: IdempotencyFingerprint,
        targetClass: Class<*>,
    ): FingerprintParameter {
        val parameterType = resolveParameterType(method, parameterIndex, targetClass)
        val provider = resolveProvider(annotation, parameterType)
        val providerSubjectType = resolveProviderSubjectType(provider, annotation.providerBean)
        require(providerSubjectType.resolve() == null || providerSubjectType.isAssignableFrom(parameterType)) {
            "Fingerprint provider for $providerSubjectType cannot accept parameter of type $parameterType"
        }

        @Suppress("UNCHECKED_CAST")
        return FingerprintParameter(parameterIndex, provider as IdempotencyFingerprintProvider<Any?>)
    }

    private fun resolveParameterType(
        method: Method,
        parameterIndex: Int,
        targetClass: Class<*>,
    ): ResolvableType {
        val rawType = method.parameterTypes[parameterIndex]
        if (rawType.isPrimitive) {
            return ResolvableType.forClass(ClassUtils.resolvePrimitiveIfNecessary(rawType))
        }

        return ResolvableType.forMethodParameter(method, parameterIndex, targetClass)
    }

    private fun resolveProvider(
        annotation: IdempotencyFingerprint,
        parameterType: ResolvableType,
    ): IdempotencyFingerprintProvider<*> {
        val providerBeanName = annotation.providerBean
        val providerClass = annotation.provider.java
        val selectsByClass = providerClass != providerInterface
        require(providerBeanName.isEmpty() || !selectsByClass) { "Choose provider or providerBean, not both" }

        if (providerBeanName.isNotEmpty()) return beanFactory.getBean(providerBeanName, providerInterface)
        if (selectsByClass) return beanFactory.getBeanProvider(providerClass).getObject()

        val providerType = ResolvableType.forClassWithGenerics(providerInterface, parameterType)

        return beanFactory.getBeanProvider<IdempotencyFingerprintProvider<*>>(providerType).getObject()
    }

    private fun resolveProviderSubjectType(
        provider: IdempotencyFingerprintProvider<*>,
        providerBeanName: String,
    ): ResolvableType {
        val implementationType = ResolvableType.forClass(providerInterface, AopProxyUtils.ultimateTargetClass(provider))
        if (providerBeanName.isEmpty() || !implementationType.hasUnresolvableGenerics()) {
            return implementationType.getGeneric()
        }

        // A lambda can erase the subject type that its @Bean factory method declares.
        return try {
            val declaredType = beanFactory.getMergedBeanDefinition(providerBeanName).resolvableType
            declaredType.`as`(providerInterface).getGeneric()
        } catch (_: NoSuchBeanDefinitionException) {
            // Manually registered singletons can lack bean definition metadata.
            implementationType.getGeneric()
        }
    }

    /** Applies the part limit and version rules of [RequestFingerprint] before the first invocation. */
    private fun validateParameters(parameters: List<FingerprintParameter>) {
        if (parameters.isEmpty()) return

        val builder = RequestFingerprint.builder()
        parameters.forEach { builder.add("validation", it.providerVersion()) }
        builder.build()
    }
}
