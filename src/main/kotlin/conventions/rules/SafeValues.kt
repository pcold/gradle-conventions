package conventions.rules

import org.jetbrains.kotlin.analysis.api.KaConstantInitializerValue
import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.symbols.KaClassKind
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaPropertySymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaIntersectionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.analysis.api.types.KaTypeArgumentWithVariance
import org.jetbrains.kotlin.analysis.api.types.KaTypeParameterType
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtNameReferenceExpression
import org.jetbrains.kotlin.types.Variance

private const val MAX_TYPE_DEPTH = 5
private const val CLASS_REFERENCE = "kotlin.reflect.KClass"
private val qualifiedName = Regex("""[^\s.<>()*=]+(\.[^\s.<>()*=]+)+""")

private val scalarTypes =
    listOf("Byte", "Short", "Int", "Long", "Float", "Double", "Boolean", "time.Duration").map { "kotlin.$it" }.toSet() +
        listOf(
            "Instant", "LocalDate", "LocalDateTime", "LocalTime", "OffsetDateTime", "OffsetTime", "ZonedDateTime", "Duration",
            "Period", "Year", "YearMonth", "MonthDay", "ZoneId", "ZoneOffset",
        ).map { "java.time.$it" } + setOf(CLASS_REFERENCE, "java.util.UUID")

private val containerTypes =
    listOf("Collection", "Iterable", "List", "Map", "Set").flatMap { listOf(it, "Mutable$it") }
        .map { "kotlin.collections.$it" }.toSet() + setOf("kotlin.Array", "kotlin.sequences.Sequence")

internal class SafeValues(additionalTypes: List<String>) {
    private val safeTypes = scalarTypes + additionalTypes.onEach {
        require(it.matches(qualifiedName)) { "UnsafeMessageInterpolation needs fully qualified names in `additionalSafeTypes`, not `$it`." }
    }

    fun KaSession.unsafeReason(expression: KtExpression): String? {
        val type = expression.expressionType?.let { normalized(it) }
        return when {
            type == null -> "of a type that does not resolve"
            rendersSafely(type, 0) || isConstant(expression) || isClassName(expression) -> null
            type.isStringType -> "a String that is not a constant"
            type is KaClassType -> "of type ${type.classId.shortClassName.asString()}"
            type is KaTypeParameterType -> "of the type parameter ${type.symbol.name.asString()}"
            type is KaIntersectionType -> "of an intersection type"
            else -> "of a type that does not resolve"
        }
    }

    @OptIn(KaExperimentalApi::class)
    fun KaSession.isConstant(expression: KtExpression): Boolean {
        if (expression.evaluate() != null) return true
        val property = expression.selectedName()?.resolveSymbol() as? KaPropertySymbol ?: return false
        return property.isVal && property.modality == KaSymbolModality.FINAL && property.getter?.isNotDefault != true &&
            property.initializer is KaConstantInitializerValue
    }

    private fun KaSession.rendersSafely(type: KaType, depth: Int): Boolean {
        if (depth > MAX_TYPE_DEPTH) return false
        val expanded = normalized(type)
        if (expanded is KaTypeParameterType) return expanded.symbol.upperBounds.any { rendersSafely(it, depth + 1) }
        if (expanded is KaIntersectionType) return expanded.conjuncts.any { rendersSafely(it, depth + 1) }
        if (expanded !is KaClassType) return false
        return when (expanded.classId.asFqNameString()) {
            in safeTypes -> true
            in containerTypes -> expanded.typeArguments.all {
                it is KaTypeArgumentWithVariance && it.variance != Variance.IN_VARIANCE && rendersSafely(it.type, depth + 1)
            }
            else -> isOneToken(expanded, depth)
        }
    }

    private fun KaSession.isOneToken(type: KaClassType, depth: Int): Boolean {
        val symbol = type.symbol as? KaNamedClassSymbol ?: return false
        if (symbol.classKind == KaClassKind.ENUM_CLASS) return true
        if (!symbol.isInline) return false
        val wrapped = symbol.declaredMemberScope.constructors.firstOrNull { it.isPrimary }?.valueParameters?.singleOrNull()?.returnType
        return wrapped != null && (normalized(wrapped).isStringType || rendersSafely(wrapped, depth + 1))
    }

    private fun KaSession.isClassName(expression: KtExpression): Boolean {
        if (expression !is KtDotQualifiedExpression || expression.selectedName()?.getReferencedName() != "simpleName") return false
        val receiver = expression.receiverExpression.expressionType?.let { normalized(it) } as? KaClassType
        return receiver?.classId?.asFqNameString() == CLASS_REFERENCE
    }
}

internal fun KtExpression.selectedName(): KtNameReferenceExpression? = when (this) {
    is KtNameReferenceExpression -> this
    is KtDotQualifiedExpression -> selectorExpression as? KtNameReferenceExpression
    else -> null
}
