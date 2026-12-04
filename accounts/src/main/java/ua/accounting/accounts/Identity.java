package ua.accounting.accounts;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/identity")
public class Identity {
  private final JdbcTemplate db;
  private final SecureRandom random = new SecureRandom();

  public Identity(JdbcTemplate db) {
    this.db = db;
  }

  public record Credentials(String email, String password, String invite) {}

  public record Person(long id, long household, boolean owner, String email) {}

  public record Session(String token, Person person) {}

  public record Invitation(String code) {}

  private byte[] bytes(int n) {
    byte[] value = new byte[n];
    random.nextBytes(value);
    return value;
  }

  static String digest(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  private byte[] derive(String pass, byte[] salt) {
    var spec = new PBEKeySpec(pass.toCharArray(), salt, 240000, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException(ex);
    } finally {
      spec.clearPassword();
    }
  }

  private String token() {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes(32));
  }

  static ResponseStatusException denied() {
    return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Потрібен вхід");
  }

  Person user(String header) {
    if (header == null || !header.startsWith("Bearer ")) throw denied();
    var people =
        db.query(
            """
            select u.* from app_users u join app_sessions s on s.user_id=u.id
            where s.hash=? and s.expires>now()
            """,
            (rs, i) ->
                new Person(
                    rs.getLong("id"),
                    rs.getLong("household_id"),
                    rs.getBoolean("owner"),
                    rs.getString("email")),
            digest(header.substring(7)));
    return people.stream().findFirst().orElseThrow(Identity::denied);
  }

  Session session(long id) {
    String token = token();
    db.update(
        "insert into app_sessions(hash,user_id,expires) values(?,?,now()+interval '12 hours')",
        digest(token),
        id);
    return new Session(token, user("Bearer " + token));
  }

  @Transactional
  @PostMapping("/register")
  public Session register(@RequestBody Credentials c) {
    String mail = Objects.toString(c.email(), "").strip().toLowerCase(Locale.ROOT);
    if (!mail.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
        || mail.length() > 254
        || c.password() == null
        || c.password().length() < 10
        || c.password().length() > 256)
      throw Ledger.bad("Вкажіть електронну адресу та пароль від 10 до 256 символів");
    boolean owner = c.invite() == null || c.invite().isBlank();
    Long house;
    if (owner)
      house = db.queryForObject("insert into households default values returning id", Long.class);
    else {
      var found =
          db.queryForList(
              "delete from invites where hash=? and expires>now() returning household_id",
              Long.class,
              digest(c.invite().strip()));
      if (found.isEmpty()) throw Ledger.bad("Запрошення недійсне");
      house = found.getFirst();
    }
    byte[] salt = bytes(16);
    var ids =
        db.queryForList(
            "insert into app_users(email,salt,pass_hash,household_id,owner) values(?,?,?,?,?) on"
                + " conflict(email) do nothing returning id",
            Long.class,
            mail,
            salt,
            derive(c.password(), salt),
            house,
            owner);
    if (ids.isEmpty()) throw Ledger.bad("Не вдалося створити обліковий запис");
    return session(ids.getFirst());
  }

  @Transactional
  @PostMapping("/login")
  public Session login(@RequestBody Credentials c) {
    var rows =
        db.queryForList(
            "select id,salt,pass_hash from app_users where email=?",
            Objects.toString(c.email(), "").strip().toLowerCase(Locale.ROOT));
    if (c.password() == null || c.password().length() > 256) throw denied();
    byte[] salt = rows.isEmpty() ? new byte[16] : (byte[]) rows.getFirst().get("salt");
    byte[] value = derive(c.password(), salt);
    if (rows.isEmpty() || !MessageDigest.isEqual(value, (byte[]) rows.getFirst().get("pass_hash")))
      throw denied();
    return session(((Number) rows.getFirst().get("id")).longValue());
  }

  @GetMapping("/me")
  public Person me(@RequestHeader(value = "Authorization", required = false) String header) {
    return user(header);
  }

  @PostMapping("/invite")
  public Invitation invite(
      @RequestHeader(value = "Authorization", required = false) String header) {
    var person = user(header);
    if (!person.owner())
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Запрошує власник домогосподарства");
    String code = token();
    db.update(
        "insert into invites values(?,?,now()+interval '24 hours')",
        digest(code),
        person.household());
    return new Invitation(code);
  }

  @PostMapping("/logout")
  public void logout(@RequestHeader(value = "Authorization", required = false) String header) {
    user(header);
    db.update("delete from app_sessions where hash=?", digest(header.substring(7)));
  }
}
