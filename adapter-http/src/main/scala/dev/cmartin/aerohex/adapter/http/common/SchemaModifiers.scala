package dev.cmartin.aerohex.adapter.http.common

import sttp.tapir.{Schema, Validator}

// Shared Tapir Schema field modifiers for value shapes reused verbatim across resources'
// create/update request DTOs (e.g. a countryCode reference field on both Airline and Airport).
object SchemaModifiers:
  val countryCode: Schema[String] => Schema[String] = _.description("ISO 3166-1 alpha-2 country code.")
    .validate(Validator.minLength(2))
    .validate(Validator.maxLength(2))
    .validate(Validator.pattern(CodePatterns.alpha2))
    .encodedExample("ES")

  // BR-14: a required text can't be empty or only whitespace. The rule is a pattern, not a custom
  // validator, so that it shows up in the OpenAPI spec.
  def requiredText(description: String, example: String, maxLength: Int): Schema[String] => Schema[String] =
    _.description(description)
      .validate(Validator.minLength(1))
      .validate(Validator.maxLength(maxLength))
      .validate(Validator.pattern(CodePatterns.requiredText))
      .encodedExample(example)

  // The bound belongs to the text inside the Option, so the schema is built from the inside out
  // instead of modifying the one it receives.
  def optionalText(
      description: String,
      example: String,
      maxLength: Int
  ): Schema[Option[String]] => Schema[Option[String]] =
    _ =>
      Schema.schemaForString
        .validate(Validator.maxLength(maxLength))
        .validate(Validator.pattern(CodePatterns.noControlCharacters))
        .asOption
        .description(description)
        .encodedExample(example)
