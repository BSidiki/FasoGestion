package bf.fasogestion.partner;

import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.domain.partner.Customer;
import bf.fasogestion.domain.partner.CustomerRepository;
import bf.fasogestion.domain.partner.Supplier;
import bf.fasogestion.domain.partner.SupplierRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fiches clients et fournisseurs, le strict necessaire aux achats et aux ventes a credit.
 * L'encours client vient de fn_customer_outstanding (ventes validees non soldees).
 */
@Service
public class PartnerService {

    private final SupplierRepository suppliers;
    private final CustomerRepository customers;
    private final FasoGestionSql sql;

    public PartnerService(SupplierRepository suppliers, CustomerRepository customers, FasoGestionSql sql) {
        this.suppliers = suppliers;
        this.customers = customers;
        this.sql = sql;
    }

    public record PartnerRequest(@Size(max = 40) String code, @NotBlank @Size(max = 160) String name,
                                 @Size(max = 30) String phone, @Size(max = 160) String email, String address,
                                 @PositiveOrZero BigDecimal creditLimit, Boolean active) {}

    public record SupplierView(UUID id, String code, String name, String phone, String email, String address,
                               boolean active) {}

    public record CustomerView(UUID id, String code, String name, String phone, String email, String address,
                               BigDecimal creditLimit, BigDecimal outstanding, boolean active) {}

    @Transactional(readOnly = true)
    public List<SupplierView> suppliers(CurrentUser user) {
        return suppliers.findByStoreId(user.storeId(), Sort.by("name")).stream().map(PartnerService::view).toList();
    }

    @Transactional(timeout = 10)
    public SupplierView createSupplier(CurrentUser user, PartnerRequest r) {
        Supplier s = Supplier.create();
        s.setStoreId(user.storeId());
        apply(s, r);
        suppliers.saveAndFlush(s);
        return view(s);
    }

    @Transactional(timeout = 10)
    public SupplierView updateSupplier(CurrentUser user, UUID id, PartnerRequest r) {
        Supplier s = suppliers.findByStoreIdAndId(user.storeId(), id)
                .orElseThrow(() -> new DocumentNotFoundException("Fournisseur"));
        apply(s, r);
        suppliers.flush();
        return view(s);
    }

    @Transactional(readOnly = true)
    public List<CustomerView> customers(CurrentUser user) {
        return customers.findByStoreId(user.storeId(), Sort.by("name")).stream().map(c -> view(c, null)).toList();
    }

    @Transactional(readOnly = true)
    public CustomerView customer(CurrentUser user, UUID id) {
        Customer c = customers.findByStoreIdAndId(user.storeId(), id)
                .orElseThrow(() -> new DocumentNotFoundException("Client"));
        return view(c, sql.customerOutstanding(id));
    }

    @Transactional(timeout = 10)
    public CustomerView createCustomer(CurrentUser user, PartnerRequest r) {
        Customer c = Customer.create();
        c.setStoreId(user.storeId());
        apply(c, r);
        customers.saveAndFlush(c);
        return view(c, BigDecimal.ZERO);
    }

    @Transactional(timeout = 10)
    public CustomerView updateCustomer(CurrentUser user, UUID id, PartnerRequest r) {
        Customer c = customers.findByStoreIdAndId(user.storeId(), id)
                .orElseThrow(() -> new DocumentNotFoundException("Client"));
        apply(c, r);
        customers.flush();
        return view(c, sql.customerOutstanding(id));
    }

    private static void apply(Supplier s, PartnerRequest r) {
        s.setCode(blank(r.code()));
        s.setName(r.name().trim());
        s.setPhone(blank(r.phone()));
        s.setEmail(blank(r.email()));
        s.setAddress(r.address());
        if (r.active() != null) s.setActive(r.active());
    }

    private static void apply(Customer c, PartnerRequest r) {
        c.setCode(blank(r.code()));
        c.setName(r.name().trim());
        c.setPhone(blank(r.phone()));
        c.setEmail(blank(r.email()));
        c.setAddress(r.address());
        c.setCreditLimit(r.creditLimit());
        if (r.active() != null) c.setActive(r.active());
    }

    private static SupplierView view(Supplier s) {
        return new SupplierView(s.getId(), s.getCode(), s.getName(), s.getPhone(), s.getEmail(), s.getAddress(),
                s.getActive());
    }

    private static CustomerView view(Customer c, BigDecimal outstanding) {
        return new CustomerView(c.getId(), c.getCode(), c.getName(), c.getPhone(), c.getEmail(), c.getAddress(),
                c.getCreditLimit(), outstanding, c.getActive());
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
