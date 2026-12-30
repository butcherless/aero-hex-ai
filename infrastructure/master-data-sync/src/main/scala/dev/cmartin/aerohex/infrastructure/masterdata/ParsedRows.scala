package dev.cmartin.aerohex.infrastructure.masterdata

/** What a source file contained.
  *
  * @param rows
  *   the rows that parsed.
  * @param skippedKeys
  *   the raw natural keys of the rows that were dropped but could still be
  *   identified. The source does list them, so the sync must not delete their
  *   stored counterparts. A dropped row whose key is itself missing or
  *   malformed can't be matched to a stored one and isn't here.
  */
final case class ParsedRows[R](rows: List[R], skippedKeys: List[String])

object ParsedRows:

  /** Splits the outcome of parsing each line: a row, or the key of a skipped
    * one (`None` when it couldn't be read).
    */
  def from[R](outcomes: List[Either[Option[String], R]]): ParsedRows[R] =
    val (skipped, rows) = outcomes.partitionMap(identity)
    ParsedRows(rows, skipped.flatten)
