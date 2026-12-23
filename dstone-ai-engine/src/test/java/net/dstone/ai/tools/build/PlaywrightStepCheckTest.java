package net.dstone.ai.tools.build;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** <pre>browserRunSteps가 받는 조작 문장의 허용·거부를 봅니다.</pre> */
public class PlaywrightStepCheckTest {

	private static final String ORIGIN = "http://localhost:46627";

	private static final String[] ALLOWED = {
		"await page.goto('http://localhost:46627');",
		"await page.goto('http://localhost:46627/a/b?c=1#d')",
		"await page.getByRole('button', { name: '저장' }).click();",
		"await page.getByRole('button', { name: '저장', exact: true }).click();",
		"await page.getByRole('row', { name: 'a b' }).getByRole('button').nth(1).click();",
		"await page.getByText('목록').first().click();",
		"await page.getByText(\"it's\").last().click();",
		"await page.getByLabel('이름').fill('a');",
		"await page.getByPlaceholder('값').fill('');",
		"await page.getByTestId('x').check();",
		"await page.getByTitle('x').uncheck();",
		"await page.locator('#a > .b:nth-child(2)').dblclick();",
		"await page.locator('tr').filter({ hasText: 'a' }).locator('input').fill('1');",
		"await page.getByRole('combobox').selectOption('03');",
		"await page.getByRole('combobox').selectOption(['a', 'b']);",
		"await page.getByRole('combobox').selectOption({ label: 'a' });",
		"await page.locator('a').hover();",
		"await page.getByRole('textbox').press('Enter');",
		"await page.keyboard.press('Escape');",
		"await page.getByLabel('pw').fill('${secret:p.testPassword}');",
		"await page.frameLocator('#f').getByText('a').click();",
		"await page.locator('iframe').contentFrame().getByText('a').click();" };

	private static final String[] REFUSED = {
		"",
		"page.goto('http://localhost:46627/')",
		"await page.goto('http://dev.example.com/');",
		"await page.goto('http://localhost:4662700/');",
		"await page.goto('file:///etc/passwd');",
		"await page.evaluate('1');",
		"await page.context().request.get('http://a');",
		"await page.route('**', 'a').click();",
		"await page.locator('a').evaluate('x').click();",
		"await page.locator('a').click(); await page.locator('b').click();",
		"await page.locator('a').click().click();",
		"await page.locator('a');",
		"await page.locator(`a`).click();",
		"await page.locator(selector).click();",
		"await page.getByText(/a/).click();",
		"await page.getByLabel('a').fill('${process.env.X}');",
		"await page.getByLabel('a').fill(require('fs'));",
		"await page.locator('a').click({ position: page });",
		"await page.locator('a').filter((x) => x).click();",
		"await page.locator('a').click() || 1;",
		"await page.locator('a\n').click();",
		"await page.locator('a').click(); process.exit(1)" };

	@Test
	void 허용하는_모양() {
		for (String code : ALLOWED) {
			assertThat(PlaywrightStepCheck.check(code, ORIGIN).problem).as(code).isNull();
		}
	}

	@Test
	void 거부하는_모양() {
		for (String code : REFUSED) {
			assertThat(PlaywrightStepCheck.check(code, ORIGIN).problem).as(code).isNotNull();
		}
	}

	@Test
	void 채운_칸을_다시_읽을_식을_돌려준다() {
		PlaywrightStepCheck.Checked checked = PlaywrightStepCheck.check("await page.getByLabel('a.fill(').fill('1');", ORIGIN);
		assertThat(checked.valueOf).isEqualTo("page.getByLabel('a.fill(')");
		assertThat(PlaywrightStepCheck.check("await page.locator('a').click();", ORIGIN).valueOf).isNull();
	}
}
