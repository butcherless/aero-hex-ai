package dev.cmartin.aerohex.shared

case class Pagination(page: Int, pageSize: Int) {
  // Saturates instead of overflowing: no table has that many rows, so the page is just empty.
  def offset: Int = math.min((page - 1).toLong * pageSize, Int.MaxValue.toLong).toInt
}

object Pagination {
  val default: Pagination                         = Pagination(page = 1, pageSize = 20)
  def apply(page: Int, pageSize: Int): Pagination =
    new Pagination(math.max(1, page), math.min(100, math.max(1, pageSize)))
}
