package com.example.welfare.rules;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;

import com.example.welfare.allocation.BenefitCategory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class BenefitRuleRepository {

    private final JdbcClient jdbc;

    BenefitRuleRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    int insert(long yearlyCapMinor, Map<BenefitCategory, Long> categoryCaps) {
        int version = jdbc.sql("insert into rule_versions (yearly_cap_minor) values (:cap) returning version")
                .param("cap", yearlyCapMinor)
                .query(Integer.class)
                .single();
        categoryCaps.forEach((category, cap) -> jdbc.sql("""
                        insert into rule_category_caps (version, category, cap_minor) values (:v, :c, :cap)""")
                .param("v", version)
                .param("c", category.name())
                .param("cap", cap)
                .update());
        return version;
    }

    Optional<BenefitRule> find(int version) {
        Optional<Long> yearlyCap = jdbc.sql("select yearly_cap_minor from rule_versions where version = :v")
                .param("v", version)
                .query(Long.class)
                .optional();
        return yearlyCap.map(cap -> {
            Map<BenefitCategory, Long> caps = new EnumMap<>(BenefitCategory.class);
            jdbc.sql("select category, cap_minor from rule_category_caps where version = :v")
                    .param("v", version)
                    .query(rs -> {
                        caps.put(BenefitCategory.valueOf(rs.getString("category")), rs.getLong("cap_minor"));
                    });
            return new BenefitRule(version, cap, caps);
        });
    }

    int liveVersion() {
        return jdbc.sql("select version from rule_live").query(Integer.class).single();
    }

    void setLiveVersion(int version) {
        jdbc.sql("update rule_live set version = :v, activated_at = now()").param("v", version).update();
    }
}
