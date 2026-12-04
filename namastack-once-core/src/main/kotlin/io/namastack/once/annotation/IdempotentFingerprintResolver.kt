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
 * Resolves the fingerprint providers for an idempotent method on its concrete target class.
 *
 * Annotations from matching interface, superclass, and implementation declarations are combined.
 * Repeated annotations on the same parameter must select the same provider.
 *
 * @param beanFactory Registry used to select provider beans by subject type, class, or bean name.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal class IdempotentFingerprintResolver(
    private val beanFactory: ConfigurableListableBeanFactory,
) {
    private val providerInterface = IdempotencyFingerprintProvider::class.java

    /**
     * Selects the parameters and providers used to fingerprint invocations of the method.
     *
     * @param declarations Matching declarations with the concrete implementation first.
     * @param targetClass Application class used to resolve generic parameter types.
     * @return Validated bindings in method signature order, empty when the method has no fingerprint annotation.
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
                .annotatedParameters<IdempotencyFingerprint>(declarations)
                .sortedBy { it.index }
        require(annotations.distinctBy { it.index }.size == annotations.size) {
            "Repeated @IdempotencyFingerprint annotations on a parameter must select the same provider: $method"
        }

        val parameters = annotations.map { (index, annotation) -> bind(method, index, annotation, targetClass) }
        validateParts(parameters)

        return parameters
    }

    private fun bind(
        method: Method,
        index: Int,
        annotation: IdempotencyFingerprint,
        targetClass: Class<*>,
    ): FingerprintParameter {
        val subjectType = resolveSubjectType(method, index, targetClass)
        val provider = resolveProvider(annotation, subjectType)
        val inputType = providerInputType(provider, annotation.providerBean)
        require(inputType.resolve() == null || inputType.isAssignableFrom(subjectType)) {
            "Fingerprint provider for $inputType cannot accept parameter of type $subjectType"
        }

        @Suppress("UNCHECKED_CAST")
        return FingerprintParameter(index, provider as IdempotencyFingerprintProvider<Any?>)
    }

    private fun resolveSubjectType(
        method: Method,
        index: Int,
        targetClass: Class<*>,
    ): ResolvableType {
        val parameterType = method.parameterTypes[index]
        if (parameterType.isPrimitive) {
            return ResolvableType.forClass(ClassUtils.resolvePrimitiveIfNecessary(parameterType))
        }

        return ResolvableType.forMethodParameter(method, index, targetClass)
    }

    private fun resolveProvider(
        annotation: IdempotencyFingerprint,
        subjectType: ResolvableType,
    ): IdempotencyFingerprintProvider<*> {
        val beanName = annotation.providerBean
        val providerClass = annotation.provider.java
        val selectsByClass = providerClass != providerInterface
        require(beanName.isEmpty() || !selectsByClass) { "Choose provider or providerBean, not both" }

        if (beanName.isNotEmpty()) return beanFactory.getBean(beanName, providerInterface)
        if (selectsByClass) return beanFactory.getBeanProvider(providerClass).getObject()

        val requiredType = ResolvableType.forClassWithGenerics(providerInterface, subjectType)

        return beanFactory.getBeanProvider<IdempotencyFingerprintProvider<*>>(requiredType).getObject()
    }

    private fun providerInputType(
        provider: IdempotencyFingerprintProvider<*>,
        beanName: String,
    ): ResolvableType {
        val implementation = ResolvableType.forClass(providerInterface, AopProxyUtils.ultimateTargetClass(provider))
        if (beanName.isEmpty() || !implementation.hasUnresolvableGenerics()) return implementation.getGeneric()

        // A lambda can erase the input type that its @Bean factory method declares.
        return try {
            val declaredType = beanFactory.getMergedBeanDefinition(beanName).resolvableType
            declaredType.`as`(providerInterface).getGeneric()
        } catch (_: NoSuchBeanDefinitionException) {
            // Manually registered singletons can lack bean definition metadata.
            implementation.getGeneric()
        }
    }

    /** Applies the part limit and version rules of [RequestFingerprint] before the first invocation. */
    private fun validateParts(parameters: List<FingerprintParameter>) {
        if (parameters.isEmpty()) return

        val builder = RequestFingerprint.builder()
        parameters.forEach { builder.add("validation", it.providerVersion()) }
        builder.build()
    }
}
