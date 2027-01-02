package dev.pmcb.conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaDefinitelyNotNullType
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.builtins.jvm.JavaToKotlinClassMap
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallExpression

@OptIn(KaExperimentalApi::class)
internal fun KaSession.resolvedCallableName(expression: KtCallExpression): String? =
    expression.resolveSymbol()?.callableId?.asSingleFqName()?.asString()

internal fun KaSession.normalized(type: KaType): KaType =
    when (val expanded = type.fullyExpandedType) {
        is KaFlexibleType -> expanded.lowerBound
        is KaDefinitelyNotNullType -> expanded.original
        else -> expanded
    }

internal fun KaSession.classNames(name: FqName): Set<FqName> {
    val alias = classIds(name).firstNotNullOfOrNull { findTypeAlias(it) }
    val aliased = alias?.let { normalized(it.expandedType) as? KaClassType }?.classId
    return listOfNotNull(name, aliased?.asSingleFqName())
        .flatMap { listOfNotNull(it, JavaToKotlinClassMap.mapJavaToKotlin(it)?.asSingleFqName()) }.toSet()
}

private fun classIds(name: FqName): Sequence<ClassId> = generateSequence(ClassId.topLevel(name)) { id ->
    val packageName = id.packageFqName
    if (packageName.isRoot) null else ClassId(packageName.parent(), FqName("${packageName.shortName()}.${id.relativeClassName}"), false)
}
