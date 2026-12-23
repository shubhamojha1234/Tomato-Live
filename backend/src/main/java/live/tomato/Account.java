package live.tomato;

import jakarta.persistence.*;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

@Entity
@Table(name = "users")
class Account {
  @Id String id;
  String email, name, role, passwordHash;
  int version;

  protected Account() {}

  Account(String name, String email, String hash, String role) {
    id = java.util.UUID.randomUUID().toString();
    this.name = name;
    this.email = email;
    passwordHash = hash;
    this.role = role;
  }
}

interface Accounts extends JpaRepository<Account, String> {
  Optional<Account> findByEmail(String email);
}
