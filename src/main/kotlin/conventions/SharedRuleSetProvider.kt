package conventions

import conventions.rules.ApplyOnDataClass
import conventions.rules.CaughtExceptionLogging
import conventions.rules.ChainDepth
import conventions.rules.ElseIfChain
import conventions.rules.FullyQualifiedReference
import conventions.rules.ListIndexing
import conventions.rules.MoneyAsBinaryFloat
import conventions.rules.NonLocalReturn
import conventions.rules.PositionalBoolean
import conventions.rules.RouteDispatcherShape
import conventions.rules.SealedResultError
import conventions.rules.SilentQueryParam
import conventions.rules.ThrowingCast
import conventions.rules.TransactorInWithContext
import conventions.rules.TypeEncodedName
import conventions.rules.UnsafeMessageInterpolation
import conventions.rules.VarInProduction
import conventions.rules.Waiver
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

class SharedRuleSetProvider : RuleSetProvider {
    override val ruleSetId = RuleSetId("conventions")

    override fun instance(): RuleSet =
        RuleSet(
            ruleSetId,
            listOf(
                ::ApplyOnDataClass,
                ::CaughtExceptionLogging,
                ::ChainDepth,
                ::ElseIfChain,
                ::FullyQualifiedReference,
                ::ListIndexing,
                ::MoneyAsBinaryFloat,
                ::NonLocalReturn,
                ::PositionalBoolean,
                ::RouteDispatcherShape,
                ::SealedResultError,
                ::SilentQueryParam,
                ::ThrowingCast,
                ::TransactorInWithContext,
                ::TypeEncodedName,
                ::UnsafeMessageInterpolation,
                ::VarInProduction,
                ::Waiver,
            ),
        )
}
