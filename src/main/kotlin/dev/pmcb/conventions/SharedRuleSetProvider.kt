package dev.pmcb.conventions

import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider
import dev.pmcb.conventions.rules.ApplyOnDataClass
import dev.pmcb.conventions.rules.CaughtExceptionLogging
import dev.pmcb.conventions.rules.ChainDepth
import dev.pmcb.conventions.rules.ElseIfChain
import dev.pmcb.conventions.rules.FullyQualifiedReference
import dev.pmcb.conventions.rules.ListIndexing
import dev.pmcb.conventions.rules.MoneyAsBinaryFloat
import dev.pmcb.conventions.rules.NonLocalReturn
import dev.pmcb.conventions.rules.PositionalBoolean
import dev.pmcb.conventions.rules.RouteDispatcherShape
import dev.pmcb.conventions.rules.SealedResultError
import dev.pmcb.conventions.rules.SilentQueryParam
import dev.pmcb.conventions.rules.ThrowingCast
import dev.pmcb.conventions.rules.TransactorInWithContext
import dev.pmcb.conventions.rules.TypeEncodedName
import dev.pmcb.conventions.rules.VarInProduction
import dev.pmcb.conventions.rules.Waiver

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
                ::VarInProduction,
                ::Waiver,
            ),
        )
}
