package io.github.localledger.classify;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class MerchantCategoryMapperTest {
    @Test
    public void mapsCommonMerchants() {
        assertEquals("餐饮", MerchantCategoryMapper.map("瑞幸咖啡"));
        assertEquals("交通", MerchantCategoryMapper.map("滴滴出行"));
        assertEquals("购物", MerchantCategoryMapper.map("盒马鲜生"));
    }

    @Test
    public void returnsNullForUnknownOrBlank() {
        assertNull(MerchantCategoryMapper.map(""));
        assertNull(MerchantCategoryMapper.map(null));
        assertNull(MerchantCategoryMapper.map("张三"));
    }
}
