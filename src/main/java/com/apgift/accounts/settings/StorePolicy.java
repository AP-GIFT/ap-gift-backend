package com.apgift.accounts.settings;

import com.apgift.common.audit.AuditableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A store policy or FAQ entry (table "store_policies"). Only published entries are public. */
@Entity
@Table(name = "store_policies")
public class StorePolicy extends AuditableEntity {

    public enum Category {
        POLICY,
        FAQ
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 60)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Category category;

    @Column(nullable = false, length = 150)
    private String title;

    @Column(nullable = false)
    private String content;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(nullable = false)
    private boolean published;

    protected StorePolicy() {
    }

    StorePolicy(String slug) {
        this.slug = slug;
    }

    void update(Category category, String title, String content, int displayOrder, boolean published) {
        this.category = category;
        this.title = title;
        this.content = content;
        this.displayOrder = displayOrder;
        this.published = published;
    }

    public Long getId() {
        return id;
    }

    public String getSlug() {
        return slug;
    }

    public Category getCategory() {
        return category;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public int getDisplayOrder() {
        return displayOrder;
    }

    public boolean isPublished() {
        return published;
    }
}
