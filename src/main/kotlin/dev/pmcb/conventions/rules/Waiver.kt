package dev.pmcb.conventions.rules

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiWhiteSpace
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.RuleName
import dev.detekt.api.RuleSetProvider
import dev.detekt.api.config
import dev.detekt.api.valueOrDefault
import dev.pmcb.conventions.SharedRuleSetProvider
import dev.pmcb.conventions.nocomments.NoComments
import dev.pmcb.conventions.nocomments.NoCommentsRuleSetProvider
import org.jetbrains.kotlin.psi.KtAnnotationEntry
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import org.jetbrains.kotlin.psi.psiUtil.getNonStrictParentOfType
import org.jetbrains.kotlin.psi.psiUtil.nextLeaf
import java.util.ServiceLoader

class Waiver(config: Config) : Rule(config, "A suppression of a shared rule states its reason.") {
    override val ruleName = RuleName("ForbiddenSuppress")

    private val additionalRuleSetIds: List<String> by config(emptyList())
    private val noComments = NoComments(Config.empty)

    override fun visitKtFile(file: KtFile) {
        val ruleSetIds = sharedRuleSetIds + additionalRuleSetIds
        val targets = ruleSetIds.flatMap { targetsIn(it) + aliasesIn(it) }.toSet() + allRules
        file.collectDescendantsOfType<KtAnnotationEntry> { it.typeReference?.text in suppressAnnotations }
            .forEach { inspect(it, targets) }
    }

    private fun inspect(annotation: KtAnnotationEntry, targets: Set<String>) {
        val waived = annotation.valueArguments.mapNotNull { it.getArgumentExpression()?.text }
            .map { it.replace(detektPrefix, "").replace("\"", "") }
            .filter { it.substringBefore('/') in targets }
        if (waived.isEmpty() || hasReason(annotation)) return
        val message = "the suppression of ${waived.joinToString()} needs a reason; put the annotation on its own line, " +
            "followed by a comment such as `// because ...`"
        report(Finding(Entity.from(annotation), message))
    }

    private fun aliasesIn(ruleSetId: String): List<String> {
        val ruleSet = config.parent?.parent?.subConfig(ruleSetId) ?: return emptyList()
        return ruleSet.subConfigKeys().filter { it.substringBefore('/') in ruleNames.getValue(ruleSetId) }
            .flatMap { ruleSet.subConfig(it).valueOrDefault(Config.ALIASES_KEY, emptyList<String>()) }
    }

    private fun hasReason(annotation: KtAnnotationEntry): Boolean {
        val next = annotation.nextLeaf { it !is PsiWhiteSpace && it.textLength > 0 }
        return next?.getNonStrictParentOfType<PsiComment>()?.let(noComments::isReasonForSuppress) == true
    }
}

private val suppressAnnotations = setOf("Suppress", "SuppressWarnings")

private val detektPrefix = Regex("detekt[.:]", RegexOption.IGNORE_CASE)

private val allRules = setOf("ALL", "all", "All")

private val sharedRuleSetIds = listOf(SharedRuleSetProvider(), NoCommentsRuleSetProvider()).map { it.ruleSetId.value }

private val ruleNames: Map<String, List<String>> by lazy {
    ServiceLoader.load(RuleSetProvider::class.java, Waiver::class.java.classLoader)
        .associate { provider -> provider.ruleSetId.value to provider.instance().rules.keys.map { it.value } }
}

private fun targetsIn(ruleSetId: String): List<String> {
    val names = requireNotNull(ruleNames[ruleSetId]) {
        "Waiver found no rule set `$ruleSetId` from additionalRuleSetIds; the registered rule sets are ${ruleNames.keys.sorted()}."
    }
    return names.flatMap { listOf(it, "$ruleSetId:$it", "$ruleSetId.$it") } + ruleSetId
}
