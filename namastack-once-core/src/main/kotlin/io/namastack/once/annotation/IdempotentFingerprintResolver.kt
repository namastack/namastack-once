package io.namastack.once.annotation

import io.namastack.once.IdempotencyFingerprintProvider
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.NoSuchBeanDefinitionException
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.core.ResolvableType
import org.springframework.util.ClassUtils
import java.lang.reflect.Method

/**
 * Resolves the fingerprint provider for an idempotent method on its concrete target class.
 *
 * Matching interface and superclass declarations can supply the parameter annotation.
 * Repeated annotations on the same parameter must select the same provider.
 *
 * @param beanFactory Registry used to select provider beans or construct an explicit provider class.
 *
 * @author Roland Beisel
 * @since 0.2.0
 */
internal class IdempotentFingerprintResolver(
    private val beanFactory: ConfigurableListableBeanFactory,
) {
    private val providerInterface = IdempotencyFingerprintProvider::class.java

    /**
     * Selects the parameter and provider used to fingerprint invocations of the method.
     *
     * @param declarations Matching declarations with the concrete implementation first.
     * @param targetClass Application class used to resolve the parameter's generic type.
     * @return The validated binding, or null when the method has no fingerprint annotation.
     * @throws IllegalArgumentException if declarations conflict or the provider cannot accept the parameter type.
     * @throws org.springframework.beans.BeansException if Spring cannot select or construct the provider.
     */
    fun resolve(
        declarations: List<Method>,
        targetClass: Class<*>,
    ): FingerprintParameter? {
        val method = declarations.first()
        val parameters = IdempotentAnnotationResolver.annotatedParameters<IdempotencyFingerprint>(declarations)
        require(parameters.size <= 1) {
            "Declare at most one @IdempotencyFingerprint parameter with a consistent provider on $method"
        }
        val (index, annotation) = parameters.singleOrNull() ?: return null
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
        val providerClass = annotation.provider.java
        if (annotation.providerBean.isNotEmpty()) {
            require(providerClass == providerInterface) { "Choose provider or providerBean, not both" }
            return beanFactory.getBean(annotation.providerBean, providerInterface)
        }
        if (providerClass != providerInterface) {
            return beanFactory.getBeanProvider(providerClass).ifAvailable ?: beanFactory.createBean(providerClass)
        }

        val requiredType = ResolvableType.forClassWithGenerics(providerInterface, subjectType)

        return beanFactory.getBeanProvider<IdempotencyFingerprintProvider<*>>(requiredType).getObject()
    }

    private fun providerInputType(
        provider: IdempotencyFingerprintProvider<*>,
        beanName: String,
    ): ResolvableType {
        val implementation = ResolvableType.forClass(providerInterface, AopUtils.getTargetClass(provider))
        if (beanName.isEmpty() || !implementation.hasUnresolvableGenerics()) return implementation.getGeneric()

        // A lambda can erase the input type that its @Bean factory method declares.
        return try {
            val declaredType = beanFactory.getMergedBeanDefinition(beanName).resolvableType
            declaredType.`as`(providerInterface).getGeneric()
        } catch (_: NoSuchBeanDefinitionException) {
            // A manually registered singleton has no bean definition.
            implementation.getGeneric()
        }
    }
}
