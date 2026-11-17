
package com.svp.dao;

import com.svp.util.Db;
import java.sql.Connection;
import java.util.List;

public class ZoneCategoryDaoTest {

    public static void main(String[] args) throws Exception {

        try (Connection c = Db.get()) {

            // Market Road: Clothing should be allowed.
            boolean marketClothing =
                    ZoneCategoryDao.isCategoryAllowed(c, 1, "Clothing");

            // Bus Stand: Clothing should not be allowed.
            boolean busClothing =
                    ZoneCategoryDao.isCategoryAllowed(c, 2, "Clothing");

            // Lake View Park: Flowers should be allowed.
            boolean parkFlowers =
                    ZoneCategoryDao.isCategoryAllowed(c, 3, "Flowers");

            System.out.println("Market Road - Clothing: " + marketClothing);
            System.out.println("Bus Stand - Clothing: " + busClothing);
            System.out.println("Lake View Park - Flowers: " + parkFlowers);

            List<String> categories =
                    ZoneCategoryDao.findAllowedCategories(c, 1);

            System.out.println("Market Road categories: " + categories);

            if (!marketClothing || busClothing || !parkFlowers
                    || categories.size() != 4) {
                throw new AssertionError("Zone category test failed!");
            }

            System.out.println("All ZoneCategoryDao tests passed!");
        }
    }
}
