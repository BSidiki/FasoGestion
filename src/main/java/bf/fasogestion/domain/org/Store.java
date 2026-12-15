package bf.fasogestion.domain.org;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Table stores. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "stores")
public class Store {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "code", nullable = false, length = 30)
    private String code;

    @Column(name = "name", nullable = false, length = 160)
    private String name;

    @Column(name = "legal_name", length = 180)
    private String legalName;

    @Column(name = "phone", length = 30)
    private String phone;

    @Column(name = "email", length = 160)
    private String email;

    @Column(name = "address")
    private String address;

    @Column(name = "city", length = 100)
    private String city;

    /** Meme valeur par defaut que la base ('BF'). */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode = "BF";

    /** Meme valeur par defaut que la base ('XOF'). */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3)
    private String currency = "XOF";

    /** Meme valeur par defaut que la base (true). */
    @Column(name = "active", nullable = false)
    private Boolean active = Boolean.TRUE;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    protected Store() {}

    public static Store create() { return new Store(); }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getLegalName() { return legalName; }
    public void setLegalName(String legalName) { this.legalName = legalName; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(OffsetDateTime updatedAt) { this.updatedAt = updatedAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Store x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Store.class.hashCode(); }
}
