package dev.cmartin.aerohex.infrastructure.masterdata

import java.io.IOException

/** The downloaded source produced no usable row, which means its format changed
  * or the download is broken — not that every entity ceased to exist. The sync
  * stops here, because reconciling against nothing would delete every stored
  * row.
  */
final class NoValidRowsException(entity: String)
    extends IOException(s"The $entity source yielded no valid rows; aborting the sync so nothing is deleted")
