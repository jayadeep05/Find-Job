package com.rajesh.emailsystem;

import com.rajesh.emailsystem.controller.RecruiterController;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.model.RecruiterContact;
import com.rajesh.emailsystem.repository.RecruiterContactRepository;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.DataInitializer;
import com.rajesh.emailsystem.service.EmailParserService;
import com.rajesh.emailsystem.service.SmtpSettingsService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

class RecruiterControllerTest {

    private RecruiterController createController(List<RecruiterContact> contacts) {
        RecruiterContactRepository repo = Mockito.mock(RecruiterContactRepository.class);
        EmailParserService parser = Mockito.mock(EmailParserService.class);
        DataInitializer init = Mockito.mock(DataInitializer.class);
        SmtpSettingsService smtp = Mockito.mock(SmtpSettingsService.class);
        CurrentUserService current = Mockito.mock(CurrentUserService.class);

        AppUser user = new AppUser();
        user.setId(1L);
        when(current.requireCurrentUser()).thenReturn(user);
        when(repo.findByUserIdOrderByIdDesc(1L)).thenReturn(contacts);
        return new RecruiterController(repo, parser, init, smtp, current);
    }

    private RecruiterContact contact(String email, String exp) {
        RecruiterContact c = new RecruiterContact();
        c.setEmail(email);
        c.setExperience(exp);
        return c;
    }

    @Test
    void enforcesStrictExperienceBucketContainmentAndExactYearMatching() {
        List<RecruiterContact> contacts = List.of(
                contact("fresher@a.com", "Fresher"),
                contact("junior@a.com", "0–1 yrs"),
                contact("two@a.com", "2 yrs"),
                contact("mid@a.com", "2–4 yrs"),
                contact("wide@a.com", "1–15 yrs"),
                contact("multi@a.com", "1, 3–10, 20–25 yrs"),
                contact("senior@a.com", "18–20 yrs"),
                contact("plus@a.com", "15+ yrs"),
                contact("empty@a.com", "")
        );
        RecruiterController controller = createController(contacts);

        List<String> zeroToTwo = controller.listRecruiters(null, null, "0-2", null, false, null)
                .stream().map(RecruiterContact::getEmail).toList();
        assertEquals(List.of("fresher@a.com", "junior@a.com", "two@a.com"), zeroToTwo);

        List<String> twoToFour = controller.listRecruiters(null, null, "2-4", null, false, null)
                .stream().map(RecruiterContact::getEmail).toList();
        assertEquals(List.of("two@a.com", "mid@a.com"), twoToFour);

        List<String> twelvePlus = controller.listRecruiters(null, null, "12+", null, false, null)
                .stream().map(RecruiterContact::getEmail).toList();
        assertEquals(List.of("senior@a.com", "plus@a.com"), twelvePlus);

        List<String> exactTwo = controller.listRecruiters(null, null, "2", null, false, null)
                .stream().map(RecruiterContact::getEmail).toList();
        assertEquals(List.of("two@a.com", "mid@a.com", "wide@a.com"), exactTwo);

        List<String> none = controller.listRecruiters(null, null, "none", null, false, null)
                .stream().map(RecruiterContact::getEmail).toList();
        assertEquals(List.of("empty@a.com"), none);
    }
}
