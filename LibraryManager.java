import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;

/**
 * Library Management System (single-file, CLI)
 * - Admin & Member roles
 * - Book: title + author only
 * - Borrow/Return only for Members
 * - Display book numbers are re-sequenced (1..N) in lists AND edit view
 * - Serialization persistence
 */
public class LibraryManager {

    // ====== Shared CLI State ======
    private static final Scanner in = new Scanner(System.in);
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    public static void main(String[] args) {
        System.out.println("=== Library Management System ===");
        PersistenceManager pm = new PersistenceManager();
        Library lib = pm.load();
        if (lib == null) {
            lib = Library.bootstrapSample();
            pm.save(lib);
        }

        while (true) {
            System.out.println("1) Login\n2) Register\n3) Exit");
            System.out.print("Choose: ");
            String choice = in.nextLine().trim();
            switch (choice) {
                case "1": {
                    User u = handleLogin(lib);
                    if (u != null) {
                        if (u.role == Role.ADMIN) showAdminMenu(lib, pm, (Admin) u);
                        else showMemberMenu(lib, pm, (Member) u);
                    }
                    break;
                }
                case "2": handleRegister(lib, pm); break;
                case "3": pm.save(lib); System.out.println("Goodbye!"); return;
                default: System.out.println("Invalid option.");
            }
        }
    }

    // ====== Menus ======
    private static void showAdminMenu(Library lib, PersistenceManager pm, Admin admin) {
        while (true) {
            System.out.println("[Admin] Welcome, " + admin.username);
            System.out.println("1) Book Management");
            System.out.println("2) Member Management");
            System.out.println("3) Reports");
            System.out.println("4) Logout");
            System.out.print("Choose: ");
            String ch = in.nextLine().trim();
            try {
                switch (ch) {
                    case "1": handleBookManagement(lib, pm); break;
                    case "2": handleMemberManagement(lib, pm); break;
                    case "3": handleReports(lib); break;
                    case "4": pm.save(lib); return;
                    default: System.out.println("Invalid option.");
                }
            } catch (Exception ex) {
                System.out.println("Error: " + ex.getMessage());
            }
        }
    }

    private static void showMemberMenu(Library lib, PersistenceManager pm, Member member) {
        while (true) {
            System.out.println("[Member] Welcome, " + member.username);
            System.out.println("1) Search Books");
            System.out.println("2) My Loans");
            System.out.println("3) Borrow/Return");
            System.out.println("4) Logout");
            System.out.print("Choose: ");
            String ch = in.nextLine().trim();
            try {
                switch (ch) {
                    case "1": searchBooks(lib); break;
                    case "2": listMemberLoans(lib, member); break;
                    case "3": handleBorrowReturnForMember(lib, pm, member); break;
                    case "4": pm.save(lib); return;
                    default: System.out.println("Invalid option.");
                }
            } catch (Exception ex) {
                System.out.println("Error: " + ex.getMessage());
            }
        }
    }

    // ====== Auth ======
    private static User handleLogin(Library lib) {
        System.out.print("Username: ");
        String u = in.nextLine().trim();
        System.out.print("Password: ");
        String p = in.nextLine();
        System.out.print("Login as (1=Admin, 2=Member): ");
        String r = in.nextLine().trim();
        Role chosen = r.equals("1") ? Role.ADMIN : Role.MEMBER;

        User user = lib.usersByName.get(u);
        if (user == null) { System.out.println("No such user."); return null; }
        if (!PersistenceManager.hash(p).equals(user.passwordHash)) { System.out.println("Wrong password."); return null; }
        if (user.role != chosen) { System.out.println("Role mismatch. You are registered as " + user.role + "."); return null; }
        return user;
    }

    private static void handleRegister(Library lib, PersistenceManager pm) {
        System.out.print("Choose role (1=Admin, 2=Member): ");
        String r = in.nextLine().trim();
        Role role = r.equals("1") ? Role.ADMIN : Role.MEMBER;
        System.out.print("New username: ");
        String u = in.nextLine().trim();
        if (lib.usersByName.containsKey(u)) { System.out.println("Username taken."); return; }
        System.out.print("Password: ");
        String p = in.nextLine();
        if (p.isBlank()) { System.out.println("Password cannot be empty."); return; }
        User user = (role == Role.ADMIN) ? new Admin(u, PersistenceManager.hash(p)) : new Member(u, PersistenceManager.hash(p));
        lib.usersByName.put(u, user);
        pm.save(lib);
        System.out.println("Registered " + role + " successfully.");
    }

    // ====== Book Management ======
    private static void handleBookManagement(Library lib, PersistenceManager pm) {
        while (true) {
            System.out.println("Book Management");
            System.out.println("1) Add Book");
            System.out.println("2) Edit Book");
            System.out.println("3) Delete Book");
            System.out.println("4) Search Books");
            System.out.println("5) List All Books");
            System.out.println("6) Back");
            System.out.print("Choose: ");
            String ch = in.nextLine().trim();
            switch (ch) {
                case "1": addBook(lib, pm); break;
                case "2": editBook(lib, pm); break;
                case "3": deleteBook(lib, pm); break;
                case "4": searchBooks(lib); break;
                case "5": listAllBooks(lib); break;
                case "6": return;
                default: System.out.println("Invalid option.");
            }
        }
    }

    private static void addBook(Library lib, PersistenceManager pm) {
        System.out.print("Title: "); String title = in.nextLine().trim();
        System.out.print("Author: "); String author = in.nextLine().trim();
        Book b = new Book(lib.nextBookId++, title, author);
        lib.books.put(b.id, b);
        System.out.print("How many copies to add now? ");
        int n = parseIntSafe(in.nextLine().trim(), 0);
        for (int i=0; i<n; i++) b.addCopy(lib.nextCopyId++);
        pm.save(lib);
        System.out.println("Added book with " + n + " copies.");
    }

    private static void editBook(Library lib, PersistenceManager pm) {
        Book b = pickBookByTitle(lib);
        if (b == null) return;
        int dispId = computeDisplayId(lib, b);
        System.out.println("Editing: " + (dispId > 0 ? b.detailLine(dispId) : b.detailLine()));
        System.out.print("New title (blank to keep): ");
        String t = in.nextLine(); if (!t.isBlank()) b.title = t.trim();
        System.out.print("New author (blank to keep): ");
        String a = in.nextLine(); if (!a.isBlank()) b.author = a.trim();
        System.out.print("Add more copies? Enter count or 0: ");
        int add = parseIntSafe(in.nextLine().trim(), 0);
        for (int i=0; i<add; i++) b.addCopy(lib.nextCopyId++);
        pm.save(lib);
        System.out.println("Updated book.");
    }

    private static void deleteBook(Library lib, PersistenceManager pm) {
        Book b = pickBookByTitle(lib);
        if (b == null) return;
        boolean anyOnLoan = b.copies.values().stream().anyMatch(c -> c.status == CopyStatus.ISSUED);
        if (anyOnLoan) { System.out.println("Cannot delete: some copies are issued."); return; }
        lib.books.remove(b.id);
        pm.save(lib);
        System.out.println("Deleted book.");
    }

    private static void searchBooks(Library lib) {
        System.out.print("Search by (1=Title, 2=Author): ");
        String mode = in.nextLine().trim();
        System.out.print("Query: ");
        String q = in.nextLine().toLowerCase();
        List<Book> results = new ArrayList<>();
        for (Book b: lib.books.values()) {
            boolean match = switch (mode) {
                case "1" -> b.title.toLowerCase().contains(q);
                case "2" -> b.author.toLowerCase().contains(q);
                default -> false;
            };
            if (match) results.add(b);
        }
        if (results.isEmpty()) System.out.println("No matches.");
        else { int disp=1; for (Book b: results) System.out.println(b.detailLine(disp++)); }
    }

    private static void listAllBooks(Library lib) {
        if (lib.books.isEmpty()) { System.out.println("No books yet."); return; }
        int disp=1; for (Book b: lib.books.values()) System.out.println(b.detailLine(disp++));
    }

    private static Book pickBookByTitle(Library lib) {
        if (lib.books.isEmpty()) { System.out.println("No books in library."); return null; }
        System.out.print("Enter book title (or part of it): ");
        String q = in.nextLine().trim().toLowerCase();
        List<Book> matches = new ArrayList<>();
        for (Book b: lib.books.values()) if (b.title.toLowerCase().contains(q)) matches.add(b);
        if (matches.isEmpty()) { System.out.println("No book found with that name."); return null; }
        if (matches.size() == 1) return matches.get(0);
        int disp=1; for (Book b: matches) System.out.println((disp) + ") " + b.detailLine(disp++));
        System.out.print("Choose #: ");
        int idx = parseIntSafe(in.nextLine().trim(), -1);
        if (idx < 1 || idx > matches.size()) { System.out.println("Invalid selection."); return null; }
        return matches.get(idx-1);
    }

    // ====== Member Management ======
    private static void handleMemberManagement(Library lib, PersistenceManager pm) {
        while (true) {
            System.out.println("Member Management");
            System.out.println("1) List Members");
            System.out.println("2) Register Member");
            System.out.println("3) Deactivate Member");
            System.out.println("4) Back");
            System.out.print("Choose: ");
            String ch = in.nextLine().trim();
            switch (ch) {
                case "1": listMembers(lib); break;
                case "2": registerMember(lib, pm); break;
                case "3": deactivateMember(lib, pm); break;
                case "4": return;
                default: System.out.println("Invalid option.");
            }
        }
    }

    private static void listMembers(Library lib) {
        boolean any = false;
        for (User u: lib.usersByName.values()) if (u.role == Role.MEMBER) { System.out.println((Member)u); any = true; }
        if (!any) System.out.println("No members.");
    }

    private static void registerMember(Library lib, PersistenceManager pm) {
        System.out.print("Username: "); String u = in.nextLine().trim();
        if (lib.usersByName.containsKey(u)) { System.out.println("Username taken."); return; }
        System.out.print("Password: "); String p = in.nextLine();
        if (p.isBlank()) { System.out.println("Password cannot be empty."); return; }
        Member m = new Member(u, PersistenceManager.hash(p));
        lib.usersByName.put(u, m);
        pm.save(lib);
        System.out.println("Member registered.");
    }

    private static void deactivateMember(Library lib, PersistenceManager pm) {
        System.out.print("Member username: "); String u = in.nextLine().trim();
        User user = lib.usersByName.get(u);
        if (!(user instanceof Member)) { System.out.println("No such member."); return; }
        Member m = (Member) user;
        boolean anyActiveLoans = lib.loans.values().stream().anyMatch(l -> l.member.equals(m) && l.returnDate == null);
        if (anyActiveLoans) { System.out.println("Cannot deactivate: member has active loans."); return; }
        lib.usersByName.remove(u);
        pm.save(lib);
        System.out.println("Member deactivated.");
    }

    // ====== Borrow / Return (Member only) ======
    private static void handleBorrowReturnForMember(Library lib, PersistenceManager pm, Member member) {
        while (true) {
            System.out.println("Borrow/Return");
            System.out.println("1) Issue Book to me (by name)");
            System.out.println("2) Return a Book");
            System.out.println("3) Renew a Loan");
            System.out.println("4) Back");
            System.out.print("Choose: ");
            String ch = in.nextLine().trim();
            switch (ch) {
                case "1": issueBookToMember(lib, pm, member); break;
                case "2": returnBookByMember(lib, pm, member); break;
                case "3": renewLoanByMember(lib, pm, member); break;
                case "4": return;
                default: System.out.println("Invalid option.");
            }
        }
    }

    private static void issueBookToMember(Library lib, PersistenceManager pm, Member m) {
        if (countActiveLoans(lib, m) >= lib.policy.maxBooksPerMember) { System.out.println("Loan limit reached for member."); return; }
        Book b = pickBookByTitle(lib);
        if (b == null) return;
        Optional<Copy> free = b.copies.values().stream().filter(c -> c.status == CopyStatus.AVAILABLE).findFirst();
        if (free.isEmpty()) { System.out.println("No available copies."); return; }
        Copy c = free.get();
        LocalDate issueDate = LocalDate.now();
        LocalDate dueDate = issueDate.plusDays(lib.policy.loanDays);
        Loan loan = new Loan(lib.nextLoanId++, m, b, c, issueDate, dueDate);
        lib.loans.put(loan.id, loan);
        c.status = CopyStatus.ISSUED;
        pm.save(lib);
        System.out.println("Issued copy #" + c.copyId + " of '" + b.title + "' to " + m.username + ". Due: " + dueDate);
    }

    private static void returnBookByMember(Library lib, PersistenceManager pm, Member m) {
        Loan loan = pickActiveLoanForMember(lib, m);
        if (loan == null) return;
        finalizeReturn(lib, pm, loan);
    }

    private static void finalizeReturn(Library lib, PersistenceManager pm, Loan loan) {
        loan.returnDate = LocalDate.now();
        loan.copy.status = CopyStatus.AVAILABLE;
        long overdueDays = loan.daysOverdue();
        if (overdueDays > 0) {
            double fine = lib.policy.finePerDay * overdueDays;
            loan.fineCharged = fine;
            System.out.println("Returned late by " + overdueDays + " days. Fine: Rs." + String.format("%.2f", fine));
        } else {
            System.out.println("Returned on time. No fine.");
        }
        pm.save(lib);
    }

    private static void renewLoanByMember(Library lib, PersistenceManager pm, Member m) {
        Loan loan = pickActiveLoanForMember(lib, m);
        if (loan == null) return;
        if (loan.renewals >= lib.policy.maxRenewals) { System.out.println("Renewal limit reached."); return; }
        loan.dueDate = loan.dueDate.plusDays(lib.policy.loanDays);
        loan.renewals++;
        pm.save(lib);
        System.out.println("Renewed. New due: " + loan.dueDate);
    }

    private static void listMemberLoans(Library lib, Member m) {
        boolean any = false;
        for (Loan l: lib.loans.values()) { if (l.member.equals(m)) { System.out.println(l); any = true; } }
        if (!any) System.out.println("You have no loans yet.");
    }

    private static Loan pickActiveLoanForMember(Library lib, Member m) {
        List<Loan> active = new ArrayList<>();
        for (Loan l: lib.loans.values()) if (l.returnDate == null && l.member.equals(m)) active.add(l);
        if (active.isEmpty()) { System.out.println("You have no active loans."); return null; }
        for (int i=0;i<active.size();i++) System.out.println((i+1) + ") " + active.get(i));
        System.out.print("Select #: ");
        int idx = parseIntSafe(in.nextLine().trim(), -1) - 1;
        if (idx<0||idx>=active.size()) { System.out.println("Invalid."); return null; }
        return active.get(idx);
    }

    private static int countActiveLoans(Library lib, Member m) {
        int c = 0; for (Loan l: lib.loans.values()) if (l.member.equals(m) && l.returnDate == null) c++; return c;
    }

    // ====== Reports ======
    private static void handleReports(Library lib) {
        while (true) {
            System.out.println("Reports");
            System.out.println("1) Inventory (Available vs Issued)");
            System.out.println("2) Overdue Loans");
            System.out.println("3) Export Inventory CSV");
            System.out.println("4) Back");
            System.out.print("Choose: ");
            String ch = in.nextLine().trim();
            switch (ch) {
                case "1": reportInventory(lib); break;
                case "2": listOverdue(lib); break;
                case "3": exportInventoryCSV(lib); break;
                case "4": return;
                default: System.out.println("Invalid option.");
            }
        }
    }

    private static void reportInventory(Library lib) {
        int totalCopies = 0, issued = 0, available = 0;
        for (Book b: lib.books.values()) {
            for (Copy c: b.copies.values()) {
                totalCopies++;
                if (c.status == CopyStatus.AVAILABLE) available++; else if (c.status == CopyStatus.ISSUED) issued++;
            }
        }
        System.out.println("Total copies: " + totalCopies + ", Available: " + available + ", Issued: " + issued);
    }

    private static void listOverdue(Library lib) {
        LocalDate today = LocalDate.now();
        boolean any = false;
        for (Loan l: lib.loans.values()) {
            if (l.returnDate == null && l.dueDate.isBefore(today)) { System.out.println(l); any = true; }
        }
        if (!any) System.out.println("No overdue loans.");
    }

    private static void exportInventoryCSV(Library lib) {
        File f = new File("inventory.csv");
        try (PrintWriter pw = new PrintWriter(new FileWriter(f))) {
            pw.println("BookId,Title,Author,CopyId,Status");
            for (Book b: lib.books.values()) {
                for (Copy c: b.copies.values()) {
                    pw.println(b.id + "," + escapeCsv(b.title) + "," + escapeCsv(b.author) + "," + c.copyId + "," + c.status);
                }
            }
            pw.flush();
            System.out.println("Exported to " + f.getAbsolutePath());
        } catch (IOException e) {
            System.out.println("Failed to export: " + e.getMessage());
        }
    }

    private static String escapeCsv(String s) {
        if (s.contains(",") || s.contains("\"")) return '"' + s.replace("\"", "\"\"") + '"';
        return s;
    }

    // ====== Model ======
    enum Role { ADMIN, MEMBER }
    enum CopyStatus { AVAILABLE, ISSUED, LOST }

    static abstract class User implements Serializable {
        String username;
        String passwordHash;
        Role role;
        User(String username, String passwordHash, Role role) { this.username = username; this.passwordHash = passwordHash; this.role = role; }
        public String toString() { return role + "{" + username + "}"; }
    }

    static class Admin extends User { Admin(String u, String h) { super(u, h, Role.ADMIN);} }
    static class Member extends User { Member(String u, String h) { super(u, h, Role.MEMBER);} }

    static class Book implements Serializable {
        int id;
        String title, author;
        Map<Integer, Copy> copies = new LinkedHashMap<>();
        Book(int id, String title, String author) { this.id=id; this.title=title; this.author=author; }
        void addCopy(int copyId) { copies.put(copyId, new Copy(copyId)); }
        // displayId-aware detail line for UI lists
        String detailLine(int displayId) { return String.format("#%d %s / %s copies:%d avail:%d", displayId, title, author, copies.size(), availableCount()); }
        // fallback detail line using internal id
        String detailLine() { return String.format("#%d %s / %s copies:%d avail:%d", id, title, author, copies.size(), availableCount()); }
        int availableCount() { int c=0; for (Copy x: copies.values()) if (x.status==CopyStatus.AVAILABLE) c++; return c; }
        public String toString(){ return detailLine(); }
    }

    static class Copy implements Serializable {
        int copyId; CopyStatus status = CopyStatus.AVAILABLE;
        Copy(int id){ this.copyId=id; }
        public String toString(){ return "Copy{"+copyId+","+status+"}"; }
    }

    static class Loan implements Serializable {
        int id; Member member; Book book; Copy copy;
        LocalDate issueDate; LocalDate dueDate; LocalDate returnDate; // null if active
        int renewals = 0; double fineCharged = 0.0;
        Loan(int id, Member m, Book b, Copy c, LocalDate issue, LocalDate due){ this.id=id; this.member=m; this.book=b; this.copy=c; this.issueDate=issue; this.dueDate=due; }
        long daysOverdue(){
            if (returnDate == null) return Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(dueDate, LocalDate.now()));
            return Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(dueDate, returnDate));
        }
        public String toString(){
            return String.format("Loan#%d %s -> %s [copy %d] issue:%s due:%s %s fine:%.2f",
                    id, member.username, book.title, copy.copyId, issueDate, dueDate,
                    (returnDate==null?"ACTIVE":"returned:"+returnDate), fineCharged);
        }
    }

    static class FinePolicy implements Serializable {
        int loanDays = 14; int maxBooksPerMember = 3; int maxRenewals = 1; double finePerDay = 2.0; // Rs.
    }

    static class Library implements Serializable {
        Map<String, User> usersByName = new LinkedHashMap<>();
        Map<Integer, Book> books = new LinkedHashMap<>();
        Map<Integer, Loan> loans = new LinkedHashMap<>();
        FinePolicy policy = new FinePolicy();
        int nextBookId = 1, nextCopyId = 1001, nextLoanId = 1;

        static Library bootstrapSample(){
            Library L = new Library();
            // default admin & sample member
            L.usersByName.put("admin", new Admin("admin", PersistenceManager.hash("admin")));
            L.usersByName.put("alice", new Member("alice", PersistenceManager.hash("alice")));

            // 5 books, 5 copies each
            addBookWithCopies(L, "Clean Code", "Robert C. Martin", 5);
            addBookWithCopies(L, "Atomic Habits", "James Clear", 5);
            addBookWithCopies(L, "Harry Potter", "JK Rowling", 5);
            addBookWithCopies(L, "Game of Thrones", "George R. R. Martin", 5);
            addBookWithCopies(L, "Diary of the Wimpy Kid", "Jeff Kinney", 5);

            return L;
        }

        private static void addBookWithCopies(Library L, String title, String author, int copies) {
            Book b = new Book(L.nextBookId++, title, author);
            for (int i = 0; i < copies; i++) b.addCopy(L.nextCopyId++);
            L.books.put(b.id, b);
        }
    }

    // ====== Persistence ======
    static class PersistenceManager {
        private static final String FILE = "library-data.ser";
        Library load(){
            File f = new File(FILE); if (!f.exists()) return null;
            try (ObjectInputStream ois = new ObjectInputStream(new FileInputStream(f))) { return (Library) ois.readObject(); }
            catch (Exception e) { System.out.println("Failed to load data: " + e.getMessage()); return null; }
        }
        void save(Library lib){
            try (ObjectOutputStream oos = new ObjectOutputStream(new FileOutputStream(FILE))) { oos.writeObject(lib); }
            catch (IOException e) { System.out.println("Failed to save data: " + e.getMessage()); }
        }
        static String hash(String s){
            try { MessageDigest md = MessageDigest.getInstance("SHA-256"); byte[] x = md.digest(s.getBytes()); StringBuilder sb = new StringBuilder(); for (byte b: x) sb.append(String.format("%02x", b)); return sb.toString(); }
            catch (NoSuchAlgorithmException e) { throw new RuntimeException(e); }
        }
    }

    // ====== Utils ======
    private static int parseIntSafe(String s, int fallback){ try { return Integer.parseInt(s); } catch (NumberFormatException e) { return fallback; } }
    private static int computeDisplayId(Library lib, Book target){ int i=1; for (Book b: lib.books.values()) { if (b==target) return i; i++; } return -1; }
}
