package afg.achat.afgApprovAchat.configuration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.naming.CommunicationException;
import javax.naming.Context;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import javax.naming.ldap.InitialLdapContext;
import javax.naming.ldap.LdapContext;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;


//******************************************************************************
//**  ActiveDirectory
//*****************************************************************************/
/**
 *   Provides static methods to authenticate users, change passwords, etc.
 *
 ******************************************************************************/
@Service
public class ActiveDirectory {

    @Value("${ldap.username}")
    private String ldap_username;
    @Value("${ldap.password}")
    private String ldap_password;
    @Value("${ldap.domainName}")
    private String ldap_domainName;
    @Value("${ldap.serverName}")
    private String ldap_serverName;

    private static String[] userAttributes = {
            "distinguishedName","cn","name","uid",
            "sn","givenname","memberOf","samaccountname",
            "userPrincipalName","mail","password"
    };

    private final LdapConfProperties ldapConfProperties ;

    @Autowired
    public ActiveDirectory(LdapConfProperties ldapConfProperties){
        this.ldapConfProperties = ldapConfProperties ;
    }

    public boolean authentify(String userName, String password) throws NamingException {
        if (userName == null || userName.isBlank() || password == null || password.isEmpty()) {
            // Un bind avec mot de passe vide est accepté par l'AD (bind anonyme, « unauthenticated
            // bind ») : sans ce refus, un identifiant connu suffirait pour se connecter.
            return false;
        }
        boolean isAuthenticated = false;
        LdapContext context = null;

        try {
            // 🔧 Config identique à getUsers()
            Hashtable<String, String> props = new Hashtable<>();
            props.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
            props.put(Context.PROVIDER_URL, "ldap://" + ldap_serverName);
            props.put(Context.SECURITY_PRINCIPAL, ldap_username + "@afgbank.com");
            props.put(Context.SECURITY_CREDENTIALS, ldap_password);
            props.put(Context.SECURITY_AUTHENTICATION, "simple");
            props.put(Context.REFERRAL, "follow"); // ⭐ IMPORTANT pour multi-domain

            context = new InitialLdapContext(props, null);

            // 🔍 Recherche utilisateur comme dans getUsers()
            String searchBase = "DC=afgbank,DC=com";

            String safeUser = escapeFilter(userName);

            String filter = "(|(userPrincipalName=" + safeUser + ")(sAMAccountName=" + safeUser + "))";

            SearchControls controls = new SearchControls();
            controls.setSearchScope(SearchControls.SUBTREE_SCOPE);
            controls.setCountLimit(1); // on veut un seul utilisateur

            NamingEnumeration<SearchResult> results = context.search(searchBase, filter, controls);

            if (results.hasMore()) {
                SearchResult result = results.next();
                String userDN = result.getNameInNamespace();

                // 🔐 Test du mot de passe (bind utilisateur)
                Hashtable<String, String> userEnv = new Hashtable<>();
                userEnv.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
                userEnv.put(Context.PROVIDER_URL, "ldap://" + ldap_serverName);
                userEnv.put(Context.SECURITY_PRINCIPAL, userDN);
                userEnv.put(Context.SECURITY_CREDENTIALS, password);
                userEnv.put(Context.SECURITY_AUTHENTICATION, "simple");
                userEnv.put(Context.REFERRAL, "follow");

                LdapContext userCtx = new InitialLdapContext(userEnv, null);
                userCtx.close();

                isAuthenticated = true;
            } else {
                System.out.println("Utilisateur non trouvé : " + userName);
            }

        } catch (NamingException e) {
            System.err.println("Échec d'authentification : " + userName);
            System.err.println("Détail : " + e.getMessage());
        } finally {
            if (context != null) {
                context.close();
            }
        }

        return isAuthenticated;
    }


    public User getUser(String username) throws NamingException {
        LdapContext context = null;
        try {
            Hashtable<String, String> env = new Hashtable<>();
            env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
            env.put(Context.PROVIDER_URL, "ldap://"+ldap_serverName);
            env.put(Context.SECURITY_PRINCIPAL, "CN="+ldap_username.split("\\.")[0]+" "+ldap_username.split("\\.")[1]+",OU=Service,OU=User Accounts,OU=Madagascar,DC=afgbank,DC=com");
            env.put(Context.SECURITY_CREDENTIALS, ldap_password);
            env.put(Context.SECURITY_AUTHENTICATION, "simple");
            

            context = new InitialLdapContext(env, null);
            System.out.println("Connexion LDAP établie.");
            String baseDN = "DC=afgbank,DC=com";
            String filter = "(userPrincipalName=" + escapeFilter(username) + ")";
            SearchControls controls = new SearchControls();
            controls.setSearchScope(SearchControls.SUBTREE_SCOPE);
            NamingEnumeration<SearchResult> results = context.search(baseDN, filter, controls);

            if (results.hasMore()) {
                SearchResult result = results.next();
                Attributes attrs = result.getAttributes();
                User user = new User();

                if (attrs.get("userPrincipalName") != null) {
                    user.setUserPrincipal(attrs.get("userPrincipalName").get().toString());
                }
                if (attrs.get("cn") != null) {
                    user.setCommonName(attrs.get("cn").get().toString());
                }
                if (attrs.get("distinguishedName") != null) {
                    user.setDistinguishedName(attrs.get("distinguishedName").get().toString());
                }
                if (attrs.get("mail") != null) {
                    user.setMail(attrs.get("mail").get().toString());
                }
                if (attrs.get("givenName") != null) {
                    user.setFirstName(attrs.get("givenName").get().toString());
                }

                return user;
            } else {
                System.out.println("Utilisateur non trouvé dans l'annuaire.");
                return null;
            }
        } finally {
            if (context != null) {
                context.close();
            }
        }
    }

    public User[] getUsers() throws NamingException {
        List<User> users = new ArrayList<>();


       // String searchBase = "OU=Enabled Users,OU=User Accounts,OU=Madagascar,OU=Côte d'Ivoire,dc=afgbank,dc=com";
        String searchBase = "DC=afgbank,DC=com";
        String filter = "(objectClass=user)";
        //String filter = "(&(objectClass=user)(|(distinguishedName=*OU=Madagascar*)(distinguishedName=*OU=Cote d'Ivoire*)))";

        Hashtable<String, String> props = new Hashtable<>();
        props.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
        props.put(Context.PROVIDER_URL, "ldap://"+ldap_serverName);
        //props.put(Context.SECURITY_PRINCIPAL, "CN="+ldap_username.split("\\.")[0]+" "+ldap_username.split("\\.")[1]+",OU=Service,OU=User Accounts,OU=Madagascar,OU=Côte d'Ivoire,DC=afgbank,DC=com");
        props.put(Context.SECURITY_PRINCIPAL, ldap_username + "@afgbank.com");
        props.put(Context.SECURITY_CREDENTIALS, ldap_password);
        props.put(Context.SECURITY_AUTHENTICATION, "simple");


        LdapContext context = null;
        try {
            context = new InitialLdapContext(props, null);

            SearchControls controls = new SearchControls();
            controls.setSearchScope(SearchControls.SUBTREE_SCOPE);
            controls.setReturningAttributes(userAttributes);

            NamingEnumeration<SearchResult> results = context.search(searchBase, filter, controls);

            while (results.hasMore()) {
                SearchResult result = results.next();
                Attributes attrs = result.getAttributes();

                if (attrs.get("userPrincipalName") != null) {
                    try {
                        users.add(new User(attrs));
                    } catch (Exception ex) {
                        System.err.println("Erreur utilisateur LDAP : " + ex.getMessage());
                    }
                }
            }

        } catch (NamingException e) {
            System.err.println("Erreur de connexion ou de recherche LDAP : " + e.getMessage());
            throw e;
        } finally {
            if (context != null) {
                context.close();
            }
        }

        return users.toArray(new User[0]);
    }


    /**
     * Échappe une valeur placée dans un filtre LDAP (RFC 4515), contre l'injection LDAP :
     * barre oblique inverse, *, (, ) et NUL deviennent \5c, \2a, \28, \29 et \00.
     */
    static String escapeFilter(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> sb.append("\\5c");
                case '*' -> sb.append("\\2a");
                case '(' -> sb.append("\\28");
                case ')' -> sb.append("\\29");
                case '\0' -> sb.append("\\00");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String toDC(String domainName) {
        StringBuilder buf = new StringBuilder();
        for (String token : domainName.split("\\.")) {
            if(token.length()==0)   continue;   // defensive check
            if(buf.length()>0)  buf.append(",");
            buf.append("DC=").append(token);
        }
        return buf.toString();
    }


    //**************************************************************************
    //** User Class
    //*************************************************************************/
    /** Used to represent a User in Active Directory
     */
    public static class User {

        private String distinguishedName;
        private String userPrincipal;
        private String commonName;
        private String mail;
        private String surname;
        private String firstName;
        private String samAccountName;
        private String username;

        public User() {
            super();
        }

        public User(Attributes attr) throws NamingException {
            this.distinguishedName = getAttribute(attr, "distinguishedName");
            this.userPrincipal = getAttribute(attr, "userPrincipalName");
            this.commonName = getAttribute(attr, "cn");
            this.mail = getAttribute(attr, "mail");
            this.surname = getAttribute(attr, "sn");
            this.firstName = getAttribute(attr, "givenName");
            this.samAccountName = getAttribute(attr, "samaccountname");
            this.username = getAttribute(attr, "uid");
        }

        // Getter pour les attributs
        public String getDistinguishedName() {
            return distinguishedName;
        }

        public String getUserPrincipal() {
            return userPrincipal;
        }

        public String getCommonName() {
            return commonName;
        }

        public String getMail() {
            return mail;
        }

        public String getSurname() {
            return surname;
        }

        public String getFirstName() {
            return firstName;
        }

        public String getSamAccountName() {
            return samAccountName;
        }

        public String getUsername() {
            return username;
        }

        public void setDistinguishedName(String distinguishedName) {
            this.distinguishedName = distinguishedName;
        }

        public void setUserPrincipal(String userPrincipal) {
            this.userPrincipal = userPrincipal;
        }

        public void setCommonName(String commonName) {
            this.commonName = commonName;
        }

        public void setMail(String mail) {
            this.mail = mail;
        }

        public void setSurname(String surname) {
            this.surname = surname;
        }

        public void setFirstName(String firstName) {
            this.firstName = firstName;
        }

        public void setSamAccountName(String samAccountName) {
            this.samAccountName = samAccountName;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        private String getAttribute(Attributes attr, String attributeName) {
            try {
                Attribute attribute = attr.get(attributeName);
                if (attribute != null) {
                    return (String) attribute.get();
                }
            } catch (NamingException e) {
                System.out.println("Erreur lors de la récupération de l'attribut : " + attributeName);
            }
            return null;
        }

        @Override
        public String toString() {
            return "User{" +
                    "distinguishedName='" + distinguishedName + '\'' +
                    ", userPrincipal='" + userPrincipal + '\'' +
                    ", commonName='" + commonName + '\'' +
                    ", mail='" + mail + '\'' +
                    ", surname='" + surname + '\'' +
                    ", firstName='" + firstName + '\'' +
                    ", samAccountName='" + samAccountName + '\'' +
                    ", username='" + username + '\'' +
                    '}';
        }
    }
}
