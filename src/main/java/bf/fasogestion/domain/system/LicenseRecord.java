package bf.fasogestion.domain.system;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Table licenses : cles de licence enregistrees (texte complet signe dans digital_signature, contenu dans payload).
 * Lecture seule pour l'application depuis V9 (@Immutable) : ecrite uniquement par fn_activate_license.
 */
@Entity
@Immutable
@Table(name = "licenses")
public class LicenseRecord {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, insertable = false, updatable = false)
    private UUID storeId;

    @Column(name = "installation_uuid", nullable = false, insertable = false, updatable = false)
    private UUID installationUuid;

    @Column(name = "license_serial", nullable = false, length = 80, insertable = false, updatable = false)
    private String licenseSerial;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, insertable = false, updatable = false)
    private String payload;

    @Column(name = "digital_signature", nullable = false, insertable = false, updatable = false)
    private String digitalSignature;

    @Column(name = "issued_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime issuedAt;

    @Column(name = "expires_at", insertable = false, updatable = false)
    private OffsetDateTime expiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private LicenseRecordStatus status;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected LicenseRecord() {}

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getInstallationUuid() { return installationUuid; }
    public String getLicenseSerial() { return licenseSerial; }
    public String getPayload() { return payload; }
    public String getDigitalSignature() { return digitalSignature; }
    public OffsetDateTime getIssuedAt() { return issuedAt; }
    public OffsetDateTime getExpiresAt() { return expiresAt; }
    public LicenseRecordStatus getStatus() { return status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof LicenseRecord x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return LicenseRecord.class.hashCode(); }
}
