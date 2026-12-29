package conventions.rules

import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.types.KaDefinitelyNotNullType
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType
import org.jetbrains.kotlin.analysis.api.types.KaType

internal fun KaSession.normalized(type: KaType): KaType =
    when (val expanded = type.fullyExpandedType) {
        is KaFlexibleType -> expanded.lowerBound
        is KaDefinitelyNotNullType -> expanded.original
        else -> expanded
    }
