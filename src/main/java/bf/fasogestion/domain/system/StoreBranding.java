package bf.fasogestion.domain.system;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Table store_branding (V11) : apparence choisie par l'entreprise. Ecrite par BrandingService (SQL direct,
 * avec ses controles) ; mappee ici en lecture seule pour que tout le schema reste decrit en JPA.
 */
@Entity
@Immutable
@Table(name = "store_branding")
public class StoreBranding {

    @Id
    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @Column(name = "display_name", length = 60)
    private String displayName;

    @Column(name = "slogan", length = 120)
    private String slogan;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "primary_color", length = 7)
    private String primaryColor;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "accent_color", length = 7)
    private String accentColor;

    @Column(name = "ticket_message", length = 200)
    private String ticketMessage;

    @Column(name = "logo")
    private byte[] logo;

    @Column(name = "logo_mime", length = 20)
    private String logoMime;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "updated_by")
    private UUID updatedBy;

    protected StoreBranding() {}

    public UUID getStoreId() { return storeId; }
    public String getDisplayName() { return displayName; }
    public String getSlogan() { return slogan; }
    public String getPrimaryColor() { return primaryColor; }
    public String getAccentColor() { return accentColor; }
    public String getTicketMessage() { return ticketMessage; }
    public byte[] getLogo() { return logo; }
    public String getLogoMime() { return logoMime; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public UUID getUpdatedBy() { return updatedBy; }
}
