package bf.fasogestion.domain.purchasing;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface GoodsReceiptItemRepository extends DraftLineRepository<GoodsReceiptItem, UUID> {
    List<GoodsReceiptItem> findByStoreIdAndGoodsReceiptId(UUID storeId, UUID goodsReceiptId);
}
