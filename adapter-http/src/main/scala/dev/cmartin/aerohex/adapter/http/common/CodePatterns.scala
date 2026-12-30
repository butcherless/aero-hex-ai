package dev.cmartin.aerohex.adapter.http.common

// Shared regex patterns for Validator.pattern(...) calls across Tapir
// endpoints and DTO schemas.
object CodePatterns:
  // ISO/IATA/ICAO codes differ only in length, not shape.
  val alpha2 = "[a-zA-Z]{2}"
  val alpha3 = "[a-zA-Z]{3}"
  val alpha4 = "[a-zA-Z]{4}"

  // Any text without control characters. Postgres refuses NUL in a text (it would surface as a 500)
  // and none of the others belongs in a name, a code or a search. Every free-text input that reaches
  // a query uses this pattern or requiredText's stricter one.
  val noControlCharacters = """[^\x00-\x1F\x7F]*"""

  // The same, and not blank either (BR-14).
  val requiredText = """(?!\s*$)[^\x00-\x1F\x7F]*"""
