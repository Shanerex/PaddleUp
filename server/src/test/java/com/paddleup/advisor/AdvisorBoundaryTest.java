package com.paddleup.advisor;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.auction.dto.AuctionStateDto;
import com.paddleup.auction.dto.UpcomingLotDto;
import com.paddleup.auction.service.AuctionService;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.junit.jupiter.api.Test;

/**
 * FR-123 (upcoming-lots AC-5): managers may see the set order and what is still to come, the
 * advisor never does. A class dependency check over the compiled classes: nothing in {@code
 * com.paddleup.advisor} may depend on the auction state dto (which carries the list, the next lot
 * and the unsold pool), on the upcoming row dto, or call {@code AuctionService#state}. The rule is
 * proven on fixture classes in {@code com.paddleup.boundaryfixture}, because the advisor module
 * has no classes yet.
 */
class AdvisorBoundaryTest {

  private static final String ADVISOR = "com.paddleup.advisor..";
  private static final String FIXTURE = "com.paddleup.boundaryfixture..";

  /** The shipped code only: this test and its fixtures are not part of the module. */
  private static final JavaClasses MAIN =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.paddleup");

  private static final JavaClasses FIXTURES =
      new ClassFileImporter().importPackages("com.paddleup.boundaryfixture");

  private static final ArchCondition<com.tngtech.archunit.core.domain.JavaClass> CALLS_STATE =
      new ArchCondition<>("call AuctionService#state") {
        @Override
        public void check(
            com.tngtech.archunit.core.domain.JavaClass item, ConditionEvents events) {
          for (JavaMethodCall call : item.getMethodCallsFromSelf()) {
            if (call.getTargetOwner().isEquivalentTo(AuctionService.class)
                && call.getName().equals("state")) {
              events.add(SimpleConditionEvent.satisfied(item, call.getDescription()));
            }
          }
        }
      };

  private static ArchRule noStateDto(String pkg) {
    return noClasses()
        .that()
        .resideInAPackage(pkg)
        .should()
        .dependOnClassesThat()
        .areAssignableTo(AuctionStateDto.class)
        .allowEmptyShould(true);
  }

  private static ArchRule noUpcomingDto(String pkg) {
    return noClasses()
        .that()
        .resideInAPackage(pkg)
        .should()
        .dependOnClassesThat()
        .areAssignableTo(UpcomingLotDto.class)
        .allowEmptyShould(true);
  }

  private static ArchRule noStateCall(String pkg) {
    return noClasses().that().resideInAPackage(pkg).should(CALLS_STATE).allowEmptyShould(true);
  }

  @Test
  void noAdvisorClassDependsOnTheAuctionStateOrTheUpcomingList() {
    noStateDto(ADVISOR).check(MAIN);
    noUpcomingDto(ADVISOR).check(MAIN);
    noStateCall(ADVISOR).check(MAIN);
  }

  @Test
  void theRulesCatchAFieldOfTheStateDto() {
    assertThatThrownBy(() -> noStateDto(FIXTURE).check(FIXTURES))
        .hasMessageContaining("LeakyState")
        .hasMessageNotContaining("Clean");
  }

  @Test
  void theRulesCatchAUseOfTheUpcomingRow() {
    assertThatThrownBy(() -> noUpcomingDto(FIXTURE).check(FIXTURES))
        .hasMessageContaining("LeakyUpcoming");
  }

  @Test
  void theRulesCatchACallToAuctionServiceState() {
    assertThatThrownBy(() -> noStateCall(FIXTURE).check(FIXTURES))
        .hasMessageContaining("LeakyCall");
  }
}
