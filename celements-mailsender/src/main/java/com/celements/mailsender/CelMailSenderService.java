package com.celements.mailsender;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.celements.web.plugin.cmd.IMailObjectRole;
import com.xpn.xwiki.api.Attachment;
import com.xpn.xwiki.web.Utils;

@Component
public class CelMailSenderService implements IMailSenderRole {

  private IMailObjectRole injectedMailObject;

  private static final String LETTERS = "a-zA-Z\u0153\u0152\u00C0-\u00D6\u00D8-\u00F6\u00F8-\u00FF";
  private static final String DOMAIN_CHARS = LETTERS + "0-9";
  private static final String DOMAIN_LABEL = "[" + DOMAIN_CHARS + "](?:[" + DOMAIN_CHARS
      + "-]{0,61}[" + DOMAIN_CHARS + "])?";
  private static final String TOP_LEVEL_DOMAIN = "(?:[" + LETTERS
      + "]{1,63}|[xX][nN]--[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,57}[a-zA-Z0-9])?)";
  // Use a hex escape for '/' because XWiki field validation wraps the regex in slash delimiters.
  private static final String LOCAL_ATOM = "[" + DOMAIN_CHARS + "!#$%&'*+=?^_`{|}~\\x2F-]+";
  public static final String EMAIL_VALIDATION_REGEX = "^(?=.{1,254}$)(?=.{1,64}@)" + LOCAL_ATOM
      + "(?:\\." + LOCAL_ATOM + ")*@(?:" + DOMAIN_LABEL + "\\.)+" + TOP_LEVEL_DOMAIN
      + "(?![\\s\\S])";

  public static final String EMAIL_VALIDATION_REGEX_CLASS_DEFINITIONS = "/" + EMAIL_VALIDATION_REGEX
      + "/";

  @Override
  public int sendMail(String from, String replyTo, String to, String cc, String bcc, String subject,
      String htmlContent, String textContent, List<Attachment> attachments,
      Map<String, String> others) {
    return sendMail(from, replyTo, to, cc, bcc, subject, htmlContent, textContent, attachments,
        others, false);
  }

  @Override
  public int sendMail(String from, String replyTo, String to, String cc, String bcc, String subject,
      String htmlContent, String textContent, List<Attachment> attachments,
      Map<String, String> others, boolean isLatin1) {
    IMailObjectRole sender = getNewMailObject();
    sender.setFrom(from);
    sender.setReplyTo(replyTo);
    sender.setTo(to);
    sender.setCc(cc);
    sender.setBcc(bcc);
    sender.setSubject(subject);
    sender.setHtmlContent(htmlContent, isLatin1);
    sender.setTextContent(textContent);
    sender.setAttachments(attachments);
    sender.setOthers(others);
    return sender.sendMail();
  }

  @Override
  public boolean isValidEmail(String email) {
    return (email != null) && email.matches(getEmailValidationRegex());
  }

  /**
   * use for tests only!!!
   */
  void internal_injectedMailObject(IMailObjectRole mockMailObject) {
    this.injectedMailObject = mockMailObject;
  }

  IMailObjectRole getNewMailObject() {
    if (injectedMailObject != null) {
      return injectedMailObject;
    }
    return Utils.getComponent(IMailObjectRole.class);
  }

  @Override
  public String getEmailValidationRegex() {
    return EMAIL_VALIDATION_REGEX;
  }

  @Override
  public String getEmailValidationRegexForClassDefinitions() {
    return EMAIL_VALIDATION_REGEX_CLASS_DEFINITIONS;
  }
}
