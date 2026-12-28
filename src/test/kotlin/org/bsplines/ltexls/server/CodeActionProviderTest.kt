/* Copyright (C) 2019-2025
 * Julian Valentin, Daniel Spitzer, LTeX+ Development Community
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.bsplines.ltexls.server

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.bsplines.ltexls.languagetool.LanguageToolRuleMatch
import org.bsplines.ltexls.parsing.AnnotatedTextFragment
import org.bsplines.ltexls.parsing.CodeAnnotatedTextBuilder
import org.bsplines.ltexls.parsing.CodeFragment
import org.bsplines.ltexls.settings.Settings
import org.bsplines.ltexls.settings.SettingsManager
import org.eclipse.lsp4j.CodeAction
import org.eclipse.lsp4j.CodeActionContext
import org.eclipse.lsp4j.CodeActionParams
import org.eclipse.lsp4j.Command
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.jsonrpc.messages.Either
import org.languagetool.rules.RuleMatch
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CodeActionProviderTest {
  // In server-managed mode a quick fix can only be carried out when the setting
  // has a ":"-prefixed external file for the document's language. Lean clients
  // discard a failed command result without showing it, so offering an action
  // that is certain to fail would look like success and silently do nothing.
  @Test
  fun testExternalFileCodeActionsAreWithheldWhenNoFileIsConfigured() {
    // Server-managed, no external file configured anywhere: withhold all three.
    assertEquals(emptySet(), persistingCommandsOffered(serverManaged = true, externalFile = null))

    val externalFile: File = File.createTempFile("ltex-guard-", ".txt")

    try {
      // Server-managed with a file for the document's language: offer them again.
      assertEquals(
        PERSISTING_COMMANDS,
        persistingCommandsOffered(serverManaged = true, externalFile = externalFile),
      )

      // Editor-managed (the default): the client performs the write, so a missing
      // external file must not withhold anything.
      assertEquals(
        PERSISTING_COMMANDS,
        persistingCommandsOffered(serverManaged = false, externalFile = null),
      )
    } finally {
      externalFile.delete()
    }
  }

  @Test
  fun testInlineMarkupIsPreservedBySuggestions() {
    val code = "The \\editorial[c]lassifcation was incorrect.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val fromPos: Int = code.indexOf("c]lassifcation")
    val toPos: Int = fromPos + "c]lassifcation".length
    val match = createMatch(fragment, fromPos, toPos, listOf("classification"))
    val provider = CodeActionProvider(SettingsManager())
    val document = fragment.document

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(document),
        document,
        Pair(listOf(match), listOf(fragment)),
      )

    // The diagnostic remains available, but no replacement that would delete the
    // closing delimiter or duplicate the opening delimiter is offered.
    val diagnostic = provider.createDiagnostic(match, document)
    assertEquals(fromPos, document.convertPosition(diagnostic.range.start))
    assertEquals(toPos, document.convertPosition(diagnostic.range.end))
    assertTrue(acceptSuggestionActions(result).isEmpty())
    assertTrue(result.mapNotNull { it.right }.all { it.edit == null })
  }

  @Test
  fun testSuggestionInsideInlineArgumentKeepsMarkup() {
    val code = "The \\editorial[classifcation] was wrong.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val fromPos: Int = code.indexOf("classifcation")
    val toPos: Int = fromPos + "classifcation".length
    val match = createMatch(fragment, fromPos, toPos, listOf("classification"))
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(fragment.document),
        fragment.document,
        Pair(listOf(match), listOf(fragment)),
      )

    val actions = acceptSuggestionActions(result)
    assertEquals(1, actions.size)
    assertEquals(
      "The \\editorial[classification] was wrong.\n",
      applyEdits(fragment.document, code, actions[0]),
    )
  }

  @Test
  fun testOrdinarySuggestionStillOffered() {
    val code = "The classifcation was wrong.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val fromPos: Int = code.indexOf("classifcation")
    val toPos: Int = fromPos + "classifcation".length
    val match = createMatch(fragment, fromPos, toPos, listOf("classification"))
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(fragment.document),
        fragment.document,
        Pair(listOf(match), listOf(fragment)),
      )

    val actions = acceptSuggestionActions(result)
    assertEquals(1, actions.size)
    assertEquals(
      "The classification was wrong.\n",
      applyEdits(fragment.document, code, actions[0]),
    )
  }

  @Test
  fun testCrossParagraphMatchCannotDestroyInlineMarkup() {
    val paragraph1 = "First \\editorial[c]lassifcation"
    val paragraph2 = "Second \\editorial[word] end."
    val code = "$paragraph1\n\n$paragraph2"
    val document = DocumentCheckerTest.createDocument("latex", code)
    val paragraph2FromPos: Int = paragraph1.length + 2
    val fragment1 = buildInlineFragment(paragraph1, "\\editorial[]", document, 0)
    val fragment2 =
      buildInlineFragment(paragraph2, "\\editorial[]", document, paragraph2FromPos)
    val fromPos: Int = code.indexOf("c]lassifcation")
    val toPos: Int = paragraph2FromPos + paragraph2.indexOf("word")
    val match = createMatch(fragment1, fromPos, toPos, listOf("classification"))
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(document),
        document,
        Pair(listOf(match), listOf(fragment1, fragment2)),
      )

    assertTrue(acceptSuggestionActions(result).isEmpty())
    assertTrue(result.mapNotNull { it.right }.all { it.edit == null })
  }

  @Test
  fun testNestedMarkupInsideInlineArgumentIsProtected() {
    val code = "The \\editorial[cl\\textbf{assifcation}] was wrong.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val fromPos: Int = code.indexOf("cl\\textbf{assifcation}")
    val toPos: Int = fromPos + "cl\\textbf{assifcation}".length
    val match = createMatch(fragment, fromPos, toPos, listOf("classification"))
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(fragment.document),
        fragment.document,
        Pair(listOf(match), listOf(fragment)),
      )

    assertTrue(acceptSuggestionActions(result).isEmpty())
    assertTrue(result.mapNotNull { it.right }.all { it.edit == null })
  }

  @Test
  fun testSuggestionInsideNestedCommandKeepsMarkup() {
    val code = "The \\editorial[\\textbf{classifcation}] was wrong.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val fromPos: Int = code.indexOf("classifcation")
    val toPos: Int = fromPos + "classifcation".length
    val match = createMatch(fragment, fromPos, toPos, listOf("classification"))
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(fragment.document),
        fragment.document,
        Pair(listOf(match), listOf(fragment)),
      )

    val actions = acceptSuggestionActions(result)
    assertEquals(1, actions.size)
    assertEquals(
      "The \\editorial[\\textbf{classification}] was wrong.\n",
      applyEdits(fragment.document, code, actions[0]),
    )
  }

  @Test
  fun testMultipleSuggestionActionKeepsOnlySafeMatches() {
    val code = "A \\editorial[classifcation] and B \\editorial[c]lassifcation.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val safeStart: Int = code.indexOf("classifcation")
    val safeMatch =
      createMatch(
        fragment,
        safeStart,
        safeStart + "classifcation".length,
        listOf("classification"),
      )
    val unsafeStart: Int = code.indexOf("c]lassifcation")
    val unsafeMatch =
      createMatch(
        fragment,
        unsafeStart,
        unsafeStart + "c]lassifcation".length,
        listOf("classification"),
      )
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(fragment.document),
        fragment.document,
        Pair(listOf(safeMatch, unsafeMatch), listOf(fragment)),
      )

    val actions = acceptSuggestionActions(result)
    assertEquals(1, actions.size)
    assertEquals(
      "A \\editorial[classification] and B \\editorial[c]lassifcation.\n",
      applyEdits(fragment.document, code, actions[0]),
    )
  }

  @Test
  fun testInlineDictionaryActionAddsCompleteWord() {
    val code = "The \\editorial[c]lassifcation was incorrect.\n"
    val fragment = buildInlineFragment(code, "\\editorial[]")
    val fromPos: Int = code.indexOf("c]lassifcation")
    val toPos: Int = fromPos + "c]lassifcation".length
    val match =
      createMatch(
        fragment,
        fromPos,
        toPos,
        listOf("classification"),
        ruleId = "MORFOLOGIK_RULE_EN_US",
      )
    val provider = CodeActionProvider(SettingsManager())

    val result: List<Either<Command, CodeAction>> =
      provider.generate(
        createParams(fragment.document),
        fragment.document,
        Pair(listOf(match), listOf(fragment)),
      )

    val dictionaryAction: CodeAction =
      result
        .mapNotNull { it.right }
        .first { it.command?.command == "_ltex.addToDictionary" }
    val arguments: JsonObject =
      dictionaryAction.command.arguments[0] as JsonObject
    val words: JsonArray =
      arguments
        .getAsJsonObject("words")
        .getAsJsonArray("en-US")

    assertEquals(1, words.size())
    assertEquals("classifcation", words[0].asString)
  }

  private fun buildInlineFragment(
    code: String,
    inlineCommand: String,
    document: LtexTextDocumentItem = DocumentCheckerTest.createDocument("latex", code),
    fromPos: Int = 0,
  ): AnnotatedTextFragment {
    val settings = Settings(_latexCommands = mapOf(Pair(inlineCommand, "inline")))
    val builder: CodeAnnotatedTextBuilder = CodeAnnotatedTextBuilder.create("latex")
    builder.setSettings(settings)
    val annotatedText = builder.addCode(code).build()
    val codeFragment = CodeFragment("latex", code, fromPos, settings)
    return AnnotatedTextFragment(
      annotatedText,
      codeFragment,
      document,
      builder.additionalDictionary,
      builder.inlineMarkupRanges,
    )
  }

  private fun createMatch(
    fragment: AnnotatedTextFragment,
    fromPos: Int,
    toPos: Int,
    suggestions: List<String>,
    ruleId: String = "MORFOLOGIK_RULE_EN_US",
  ): LanguageToolRuleMatch =
    LanguageToolRuleMatch(
      ruleId,
      fragment.annotatedText.plainText,
      fromPos,
      toPos,
      "Possible spelling mistake found.",
      suggestions,
      RuleMatch.Type.Hint,
      "en-US",
    )

  private fun createParams(document: LtexTextDocumentItem): CodeActionParams =
    CodeActionParams(
      TextDocumentIdentifier(document.uri),
      Range(
        document.convertPosition(0),
        document.convertPosition(document.text.length),
      ),
      CodeActionContext(emptyList()),
    )

  private fun acceptSuggestionActions(
    result: List<Either<Command, CodeAction>>,
  ): List<CodeAction> =
    result
      .mapNotNull { it.right }
      .filter { it.kind == "quickfix.ltex.acceptSuggestions" }

  private fun applyEdits(
    document: LtexTextDocumentItem,
    code: String,
    action: CodeAction,
  ): String {
    fun toEdit(textEdit: TextEdit): Pair<Int, Pair<Int, String>> =
      Pair(
        document.convertPosition(textEdit.range.start),
        Pair(document.convertPosition(textEdit.range.end), textEdit.newText),
      )

    val edits: List<Pair<Int, Pair<Int, String>>> =
      action.edit.documentChanges
        .mapNotNull { it.left }
        .flatMap { it.edits }
        .mapNotNull { it.left }
        .map { toEdit(it) }
        .sortedByDescending { it.first }

    var result = code
    for ((start: Int, endAndText: Pair<Int, String>) in edits) {
      val (end: Int, newText: String) = endAndText
      result = result.substring(0, start) + newText + result.substring(end)
    }
    return result
  }

  companion object {
    private val PERSISTING_COMMANDS: Set<String> =
      setOf("_ltex.addToDictionary", "_ltex.disableRules", "_ltex.hideFalsePositives")

    private val EXTERNAL_FILE_SETTINGS: List<String> =
      listOf("dictionary", "disabledRules", "hiddenFalsePositives")

    // Runs the code action generator over a document containing an unknown word
    // and returns which of the three persisting commands were offered.
    private fun persistingCommandsOffered(
      serverManaged: Boolean,
      externalFile: File?,
    ): Set<String> {
      val document: LtexTextDocumentItem =
        DocumentCheckerTest.createDocument("markdown", "This is an unknownword.\n")
      val settingsManager = SettingsManager()
      val checkingResult: Pair<List<LanguageToolRuleMatch>, List<AnnotatedTextFragment>> =
        DocumentChecker(settingsManager).check(document)

      if (externalFile != null) {
        settingsManager.settings = Settings.fromJson(buildSettings(externalFile), null, true)
      }

      val params =
        CodeActionParams(
          TextDocumentIdentifier(document.uri),
          Range(Position(0, 0), Position(100, 0)),
          CodeActionContext(emptyList()),
        )

      val codeActionProvider = CodeActionProvider(settingsManager)
      codeActionProvider.serverManagesExternalFiles = serverManaged

      return codeActionProvider
        .generate(params, document, checkingResult)
        .mapNotNull { it.right?.command?.command }
        .filter { it.startsWith("_ltex.") }
        .toSet()
    }

    // { <setting>: { "en-US": [":<path>"] } } for each writable setting.
    private fun buildSettings(externalFile: File): JsonObject {
      val jsonSettings = JsonObject()

      for (settingName: String in EXTERNAL_FILE_SETTINGS) {
        val entries = JsonArray()
        entries.add(":" + externalFile.absolutePath)
        val byLanguage = JsonObject()
        byLanguage.add("en-US", entries)
        jsonSettings.add(settingName, byLanguage)
      }

      return jsonSettings
    }
  }
}
