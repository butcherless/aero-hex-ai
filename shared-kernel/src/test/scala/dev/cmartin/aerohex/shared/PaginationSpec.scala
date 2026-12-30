package dev.cmartin.aerohex.shared

import zio.test.*

object PaginationSpec extends ZIOSpecDefault:

  override def spec: Spec[TestEnvironment, Any] =
    suite("Pagination")(
      test("offset skips the rows of the previous pages") {
        assertTrue(
          Pagination(page = 1, pageSize = 20).offset == 0,
          Pagination(page = 3, pageSize = 20).offset == 40
        )
      },
      // Without a limit the product overflows: these two pages would give -40 (an SQL error) and 4
      // (rows from the first page) instead of a position past the last row.
      test("offset of a huge page saturates instead of overflowing") {
        assertTrue(
          Pagination(page = Int.MaxValue, pageSize = 20).offset == Int.MaxValue,
          Pagination(page = 214748366, pageSize = 20).offset == Int.MaxValue
        )
      }
    )
